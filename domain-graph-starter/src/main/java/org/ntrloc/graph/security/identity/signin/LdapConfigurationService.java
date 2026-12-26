/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.signin;

import org.ntrloc.graph.security.secret.SecretStore;
import org.springframework.context.event.EventListener;
import org.ntrloc.graph.runtime.event.DatabaseReplacedEvent;
import org.ntrloc.graph.security.identity.signin.LdapConfigurationStore.LdapConfigurationRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ldap.CommunicationException;
import org.springframework.ldap.NameNotFoundException;
import org.springframework.ldap.NamingException;
import org.springframework.ldap.core.LdapTemplate;
import org.springframework.ldap.core.support.LdapContextSource;
import org.springframework.security.ldap.authentication.BindAuthenticator;
import org.springframework.security.ldap.authentication.LdapAuthenticator;
import org.springframework.security.ldap.search.FilterBasedLdapUserSearch;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The LDAP directory ntrloc signs people in against, stored in the database and edited by admins
 * (LdapConfigurationController), so a change applies without a restart. The bind password is write-only: it's kept as a
 * secret (SecretStore), and nothing here ever returns it.
 */
@Service
public class LdapConfigurationService {

    private static final Logger LOG = LoggerFactory.getLogger(LdapConfigurationService.class);

    /**
     * A directory that doesn't answer must fail a login quickly, not hang it: an admin can save a wrong URL, and local
     * login (tried after LDAP) is the way back in.
     */
    private static final Map<String, Object> TIMEOUTS = Map.of(
            "com.sun.jndi.ldap.connect.timeout", "5000",
            "com.sun.jndi.ldap.read.timeout", "10000");

    /**
     * Everything but the bind password.
     *
     * @param enabled whether LDAP sign-in is on
     * @param url the directory's URL
     * @param baseDn the base DN
     * @param bindDn the DN to bind as; blank for an anonymous bind
     * @param userSearchBase where users are searched for, under the base DN
     * @param userSearchFilter the filter that finds a user by the name they sign in with
     * @param emailAttribute the attribute holding a user's email
     * @param displayNameAttribute the attribute holding a user's display name
     */
    public record LdapSettings(boolean enabled, String url, String baseDn, String bindDn, String userSearchBase,
                               String userSearchFilter, String emailAttribute, String displayNameAttribute) {

        static final LdapSettings DEFAULTS =
                new LdapSettings(false, "", "", "", "ou=people", "(uid={0})", "mail", "displayName");

        LdapSettings trimmed() {
            return new LdapSettings(enabled, trim(url), trim(baseDn), trim(bindDn), trim(userSearchBase),
                    trim(userSearchFilter), trim(emailAttribute), trim(displayNameAttribute));
        }

        boolean anonymous() {
            return bindDn.isEmpty();
        }

        private static String trim(String value) {
            return value == null ? "" : value.trim();
        }
    }

    /**
     * The settings as stored.
     *
     * @param settings the settings
     * @param bindPasswordSet whether a bind password is stored
     * @param updatedAt when they were last saved; null if never
     */
    public record StoredLdapSettings(LdapSettings settings, boolean bindPasswordSet, OffsetDateTime updatedAt) {}

    /**
     * What a test of the settings found.
     *
     * @param ok whether the directory could be reached and searched
     * @param message what happened, for the admin
     */
    public record TestResult(boolean ok, String message) {}

    /**
     * The directory logins currently go to, ready to authenticate against.
     *
     * @param settings the settings in use
     * @param authenticator authenticates against the directory
     */
    public record Directory(LdapSettings settings, LdapAuthenticator authenticator) {}

    private record CachedDirectory(long version, Optional<Directory> directory) {}

    private final LdapConfigurationStore store;
    private final SecretStore secrets;
    private final AtomicReference<CachedDirectory> cached = new AtomicReference<>();

    /** Its version check would compare against a database that's gone. */
    @EventListener(DatabaseReplacedEvent.class)
    void onDatabaseReplaced() {
        cached.set(null);
    }

    /**
     * Creates the service.
     *
     * @param store the stored configuration
     * @param secrets keeps the bind password
     */
    public LdapConfigurationService(LdapConfigurationStore store, SecretStore secrets) {
        this.store = store;
        this.secrets = secrets;
    }

    /**
     * The settings as stored, or the defaults if none are.
     *
     * @return the settings
     */
    public StoredLdapSettings stored() {
        return store.find()
                .map(row -> new StoredLdapSettings(settingsOf(row), row.bindPasswordSecretId() != null, row.updatedAt()))
                .orElse(new StoredLdapSettings(LdapSettings.DEFAULTS, false, null));
    }

    /**
     * A null or blank newPassword keeps the stored one; an anonymous (blank) bind DN clears it. Disabled settings are
     * saved without validation, so an admin can save a half-finished configuration and come back to it.
     *
     * @param requested the settings to save
     * @param newPassword a new bind password
     * @param updatedBy the admin saving them
     * @return the settings as stored
     */
    @Transactional
    public StoredLdapSettings save(LdapSettings requested, String newPassword, UUID updatedBy) {
        LdapSettings settings = requested.trimmed();
        if (settings.enabled()) {
            validate(settings);
        }
        UUID previousPassword = store.find().map(LdapConfigurationRecord::bindPasswordSecretId).orElse(null);
        UUID password;
        if (settings.anonymous()) {
            password = null;
        } else if (newPassword == null || newPassword.isEmpty()) {
            password = previousPassword;
        } else if (!secrets.canKeep()) {
            throw new IllegalArgumentException("The bind password can't be saved: this server has no "
                    + "graph.security.secret.key to encrypt it with");
        } else {
            password = secrets.keep(newPassword);
        }
        if (settings.enabled() && !settings.anonymous() && password == null) {
            throw new IllegalArgumentException("A bind DN needs a password (or clear the bind DN to search anonymously)");
        }

        store.save(new LdapConfigurationRecord(settings.enabled(), settings.url(), settings.baseDn(),
                settings.bindDn(), password, settings.userSearchBase(), settings.userSearchFilter(),
                settings.emailAttribute(), settings.displayNameAttribute(), 0, null, null), updatedBy);
        if (previousPassword != null && !previousPassword.equals(password)) {
            secrets.remove(previousPassword);
        }
        LOG.info("LDAP configuration saved by user {}: {} {}", updatedBy, settings.enabled() ? "enabled," : "disabled,",
                settings.url());
        return stored();
    }

    /**
     * Binds with the given settings (the stored password, unless a new one is given) and looks up the user search base
     * -- what every login needs to work. Nothing is saved.
     *
     * @param requested the settings to test
     * @param newPassword a new bind password to test with
     * @return what the test found
     */
    public TestResult test(LdapSettings requested, String newPassword) {
        LdapSettings settings = requested.trimmed();
        try {
            validate(settings);
        } catch (IllegalArgumentException e) {
            return new TestResult(false, e.getMessage());
        }
        String password = null;
        if (!settings.anonymous()) {
            try {
                password = (newPassword == null || newPassword.isEmpty()) ? storedPassword().orElse(null) : newPassword;
            } catch (IllegalStateException e) {
                return new TestResult(false, e.getMessage());
            }
            if (password == null) {
                return new TestResult(false, "A bind DN needs a password (or clear the bind DN to search anonymously)");
            }
        }
        String searchBase = settings.userSearchBase().isEmpty()
                ? settings.baseDn() : settings.userSearchBase() + "," + settings.baseDn();
        try {
            new LdapTemplate(contextSource(settings, password)).lookup(settings.userSearchBase());
            return new TestResult(true, "Connected to " + settings.url() + " and found " + searchBase + ".");
        } catch (org.springframework.ldap.AuthenticationException e) {
            return new TestResult(false, "The directory rejected the bind DN or password.");
        } catch (CommunicationException e) {
            return new TestResult(false, "Couldn't reach " + settings.url() + ": " + rootMessage(e));
        } catch (NameNotFoundException e) {
            return new TestResult(false, "Connected, but " + searchBase + " wasn't found in the directory.");
        } catch (NamingException e) {
            return new TestResult(false, rootMessage(e));
        }
    }

    /**
     * One cheap version read per login; the directory connection is rebuilt only after a save, on whichever node next
     * needs it -- which is how a save reaches every node in a cluster.
     *
     * @return the directory, or empty if LDAP sign-in is off
     */
    public Optional<Directory> directory() {
        Optional<Long> version = store.findVersion();
        if (version.isEmpty()) {
            return Optional.empty();
        }
        CachedDirectory current = cached.get();
        if (current != null && current.version() == version.get()) {
            return current.directory();
        }
        synchronized (this) {
            LdapConfigurationRecord row = store.find().orElseThrow();
            CachedDirectory rebuilt = new CachedDirectory(row.version(), buildDirectory(row));
            cached.set(rebuilt);
            return rebuilt.directory();
        }
    }

    /**
     * Whether LDAP sign-in is on.
     *
     * @return whether it is
     */
    public boolean isEnabled() {
        return store.find().map(LdapConfigurationRecord::enabled).orElse(false);
    }

    private Optional<Directory> buildDirectory(LdapConfigurationRecord row) {
        LdapSettings settings = settingsOf(row);
        if (!settings.enabled()) {
            return Optional.empty();
        }
        String password = null;
        if (!settings.anonymous()) {
            try {
                password = secrets.read(row.bindPasswordSecretId());
            } catch (IllegalStateException e) {
                LOG.error("LDAP is enabled but can't be used: {}", e.getMessage());
                return Optional.empty();
            }
        }
        LdapContextSource contextSource = contextSource(settings, password);
        BindAuthenticator authenticator = new BindAuthenticator(contextSource);
        authenticator.setUserSearch(new FilterBasedLdapUserSearch(settings.userSearchBase(),
                settings.userSearchFilter(), contextSource));
        return Optional.of(new Directory(settings, authenticator));
    }

    private Optional<String> storedPassword() {
        return store.find().map(LdapConfigurationRecord::bindPasswordSecretId).map(secrets::read);
    }

    private static LdapContextSource contextSource(LdapSettings settings, String password) {
        LdapContextSource contextSource = new LdapContextSource();
        contextSource.setUrl(settings.url());
        contextSource.setBase(settings.baseDn());
        if (settings.anonymous()) {
            contextSource.setAnonymousReadOnly(true);
        } else {
            contextSource.setUserDn(settings.bindDn());
            contextSource.setPassword(password);
        }
        contextSource.setBaseEnvironmentProperties(TIMEOUTS);
        contextSource.afterPropertiesSet();
        return contextSource;
    }

    private static void validate(LdapSettings settings) {
        if (!settings.url().startsWith("ldap://") && !settings.url().startsWith("ldaps://")) {
            throw new IllegalArgumentException("The URL must start with ldap:// or ldaps://");
        }
        if (settings.baseDn().isEmpty()) {
            throw new IllegalArgumentException("A base DN is required");
        }
        if (!settings.userSearchFilter().contains("{0}")) {
            throw new IllegalArgumentException("The user search filter must contain {0}, where the login name goes");
        }
        if (settings.emailAttribute().isEmpty()) {
            throw new IllegalArgumentException("An email attribute is required");
        }
    }

    private static LdapSettings settingsOf(LdapConfigurationRecord row) {
        return new LdapSettings(row.enabled(), row.url(), row.baseDn(), row.bindDn(), row.userSearchBase(),
                row.userSearchFilter(), row.emailAttribute(), row.displayNameAttribute());
    }

    private static String rootMessage(Exception e) {
        Throwable root = e;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getMessage() != null ? root.getMessage() : root.getClass().getSimpleName();
    }
}
