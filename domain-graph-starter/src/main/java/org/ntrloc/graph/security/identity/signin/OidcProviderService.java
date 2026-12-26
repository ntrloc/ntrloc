/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.signin;

import org.springframework.context.event.EventListener;
import org.ntrloc.graph.runtime.event.DatabaseReplacedEvent;
import org.ntrloc.graph.security.secret.SecretStore;
import org.ntrloc.graph.security.identity.signin.OidcProviderStore.OidcProviderRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.ClientRegistrations;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The OIDC providers people can sign in with, kept in the database and edited by admins, so changes need no restart;
 * also Spring's ClientRegistrationRepository. Confidential clients only: the secret is required, stored as a secret,
 * and never returned.
 */
@Service
public class OidcProviderService implements ClientRegistrationRepository {

    private static final Logger LOG = LoggerFactory.getLogger(OidcProviderService.class);

    private static final Set<String> REQUIRED_SCOPES = Set.of("openid", "email");
    private static final String ISSUER_URI_SCHEME = "The issuer URI must start with http:// or https://";

    /**
     * Everything but the client secret. scopes is space-separated.
     *
     * @param registrationId the provider's id in ntrloc
     * @param displayName what the login page calls it
     * @param issuerUri the provider's issuer
     * @param clientId ntrloc's client id at the provider
     * @param scopes the scopes asked for
     * @param enabled whether it's offered at sign-in
     */
    public record OidcProvider(String registrationId, String displayName, String issuerUri, String clientId,
                               String scopes, boolean enabled) {

        OidcProvider normalized() {
            return new OidcProvider(trim(registrationId), trim(displayName), trim(issuerUri), trim(clientId),
                    String.join(" ", scopeSet(scopes)), enabled);
        }

        private static String trim(String value) {
            return value == null ? "" : value.trim();
        }
    }

    /**
     * A provider as stored.
     *
     * @param provider the provider
     * @param updatedAt when it was last saved
     */
    public record StoredOidcProvider(OidcProvider provider, OffsetDateTime updatedAt) {}

    /**
     * What a test of an issuer found.
     *
     * @param ok whether its discovery document could be read
     * @param message what happened, for the admin
     */
    public record TestResult(boolean ok, String message) {}

    private record CachedRegistration(long version, ClientRegistration registration) {}

    private final OidcProviderStore store;
    private final SecretStore secrets;
    private final Map<String, CachedRegistration> registrations = new ConcurrentHashMap<>();

    /** Their version checks would compare against a database that's gone. */
    @EventListener(DatabaseReplacedEvent.class)
    void onDatabaseReplaced() {
        registrations.clear();
    }

    /**
     * Creates the service.
     *
     * @param store the stored providers
     * @param secrets keeps the client secrets
     */
    public OidcProviderService(OidcProviderStore store, SecretStore secrets) {
        this.store = store;
        this.secrets = secrets;
    }

    /**
     * Every provider, as stored.
     *
     * @return the providers
     */
    public List<StoredOidcProvider> list() {
        return store.findAll().stream().map(OidcProviderService::stored).toList();
    }

    /**
     * The providers offered at sign-in.
     *
     * @return the enabled providers
     */
    public List<OidcProvider> enabledProviders() {
        return store.findAll().stream().filter(OidcProviderRecord::enabled).map(OidcProviderService::providerOf).toList();
    }

    /**
     * Creates a provider.
     *
     * @param requested the provider
     * @param clientSecret its client secret
     * @param updatedBy the admin creating it
     * @return the provider as stored
     */
    @Transactional
    public StoredOidcProvider create(OidcProvider requested, String clientSecret, UUID updatedBy) {
        OidcProvider provider = requested.normalized();
        validate(provider);
        ProviderRegistrationIds.validate(provider.registrationId());
        if (clientSecret == null || clientSecret.isEmpty()) {
            throw new IllegalArgumentException("A client secret is required");
        }
        try {
            store.insert(rowOf(provider, keep(clientSecret)), updatedBy);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("A provider with the registration ID " + provider.registrationId()
                    + " already exists");
        }
        LOG.info("OIDC provider {} created by user {}: {}", provider.registrationId(), updatedBy, provider.issuerUri());
        return stored(store.find(provider.registrationId()).orElseThrow());
    }

    /**
     * A null or blank clientSecret keeps the stored one. The registration ID can't change.
     *
     * @param registrationId the provider's id
     * @param requested the provider's new settings
     * @param clientSecret a new client secret
     * @param updatedBy the admin updating it
     * @return the provider as stored
     */
    @Transactional
    public StoredOidcProvider update(String registrationId, OidcProvider requested, String clientSecret, UUID updatedBy) {
        OidcProviderRecord existing = store.find(registrationId)
                .orElseThrow(() -> new NoSuchProviderException(registrationId));
        OidcProvider provider = new OidcProvider(registrationId, requested.displayName(), requested.issuerUri(),
                requested.clientId(), requested.scopes(), requested.enabled()).normalized();
        validate(provider);
        UUID secret = (clientSecret == null || clientSecret.isEmpty())
                ? existing.clientSecretId() : keep(clientSecret);
        store.update(rowOf(provider, secret), updatedBy);
        if (!secret.equals(existing.clientSecretId())) {
            secrets.remove(existing.clientSecretId());
        }
        LOG.info("OIDC provider {} updated by user {}: {} {}", registrationId, updatedBy,
                provider.enabled() ? "enabled," : "disabled,", provider.issuerUri());
        return stored(store.find(registrationId).orElseThrow());
    }

    /**
     * Deletes a provider, with its client secret.
     *
     * @param registrationId the provider's id
     * @param deletedBy the admin deleting it
     */
    @Transactional
    public void delete(String registrationId, UUID deletedBy) {
        OidcProviderRecord existing = store.find(registrationId).orElseThrow(() -> new NoSuchProviderException(registrationId));
        store.delete(registrationId);
        secrets.remove(existing.clientSecretId());
        registrations.remove(registrationId);
        LOG.info("OIDC provider {} deleted by user {}", registrationId, deletedBy);
    }

    /**
     * Fetches the issuer's discovery document, as a login would. Client ID and secret can only be checked by a real
     * sign-in. Nothing is saved.
     *
     * @param issuerUri the issuer
     * @return what the test found
     */
    public TestResult test(String issuerUri) {
        String issuer = issuerUri == null ? "" : issuerUri.trim();
        if (!issuer.startsWith("http://") && !issuer.startsWith("https://")) {
            return new TestResult(false, ISSUER_URI_SCHEME);
        }
        try {
            ClientRegistration discovered = ClientRegistrations.fromIssuerLocation(issuer).clientId("test").build();
            return new TestResult(true, "Found " + issuer + " (signs in at "
                    + discovered.getProviderDetails().getAuthorizationUri() + ").");
        } catch (RuntimeException e) {
            return new TestResult(false, "Couldn't read " + issuer + "/.well-known/openid-configuration: "
                    + e.getMessage());
        }
    }

    // Spring's OAuth login calls this at both ends of a sign-in: the redirect to the provider, and
    // the callback. The discovery document is fetched once per saved version of a provider, on
    // whichever node first needs it -- which is how a save reaches every node in a cluster. A
    // disabled, deleted, or unreachable provider has no registration, so no one signs in through it.
    @Override
    public ClientRegistration findByRegistrationId(String registrationId) {
        OidcProviderRecord row = store.find(registrationId).filter(OidcProviderRecord::enabled).orElse(null);
        if (row == null) {
            registrations.remove(registrationId);
            return null;
        }
        CachedRegistration cached = registrations.get(registrationId);
        if (cached != null && cached.version() == row.version()) {
            return cached.registration();
        }
        try {
            ClientRegistration registration = ClientRegistrations.fromIssuerLocation(row.issuerUri())
                    .registrationId(row.registrationId())
                    .clientName(row.displayName())
                    .clientId(row.clientId())
                    .clientSecret(secrets.read(row.clientSecretId()))
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                    .scope(scopeSet(row.scopes()))
                    .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                    .build();
            registrations.put(registrationId, new CachedRegistration(row.version(), registration));
            return registration;
        } catch (RuntimeException e) {
            LOG.warn("OIDC provider {} can't be used: {}", registrationId, e.getMessage());
            return null;
        }
    }

    private UUID keep(String clientSecret) {
        if (!secrets.canKeep()) {
            throw new IllegalArgumentException("The client secret can't be saved: this server has no "
                    + "graph.security.secret.key to encrypt it with");
        }
        return secrets.keep(clientSecret);
    }

    private static void validate(OidcProvider provider) {
        if (provider.displayName().isEmpty()) {
            throw new IllegalArgumentException("A display name is required");
        }
        if (!provider.issuerUri().startsWith("http://") && !provider.issuerUri().startsWith("https://")) {
            throw new IllegalArgumentException(ISSUER_URI_SCHEME);
        }
        if (provider.clientId().isEmpty()) {
            throw new IllegalArgumentException("A client ID is required");
        }
        if (!scopeSet(provider.scopes()).containsAll(REQUIRED_SCOPES)) {
            throw new IllegalArgumentException("The scopes must include openid and email");
        }
    }

    private static Set<String> scopeSet(String scopes) {
        Set<String> set = new LinkedHashSet<>();
        if (scopes != null) {
            Arrays.stream(scopes.split("[\\s,]+")).filter(scope -> !scope.isEmpty()).forEach(set::add);
        }
        return set;
    }

    private static OidcProviderRecord rowOf(OidcProvider provider, UUID clientSecretId) {
        return new OidcProviderRecord(provider.registrationId(), provider.displayName(), provider.issuerUri(),
                provider.clientId(), clientSecretId, provider.scopes(), provider.enabled(), 0, null);
    }

    private static OidcProvider providerOf(OidcProviderRecord row) {
        return new OidcProvider(row.registrationId(), row.displayName(), row.issuerUri(), row.clientId(),
                row.scopes(), row.enabled());
    }

    private static StoredOidcProvider stored(OidcProviderRecord row) {
        return new StoredOidcProvider(providerOf(row), row.updatedAt());
    }

    /** Thrown for a provider that doesn't exist. */
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public static class NoSuchProviderException extends RuntimeException {
        NoSuchProviderException(String registrationId) {
            super("No OIDC provider " + registrationId);
        }
    }
}
