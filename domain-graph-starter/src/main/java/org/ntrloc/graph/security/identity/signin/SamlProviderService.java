/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.signin;

import org.springframework.context.event.EventListener;
import org.ntrloc.graph.runtime.event.DatabaseReplacedEvent;
import org.ntrloc.graph.security.secret.SecretStore;
import org.ntrloc.graph.security.identity.signin.SamlProviderStore.KeyRole;
import org.ntrloc.graph.security.identity.signin.SamlProviderStore.SamlKeyRecord;
import org.ntrloc.graph.security.identity.signin.SamlProviderStore.SamlProviderRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.saml2.core.Saml2X509Credential;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistration;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrationRepository;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The SAML providers people can sign in with, kept in the database and edited by admins; also Spring's
 * RelyingPartyRegistrationRepository. Each gets its own key pair, the private key stored as a secret and never
 * returned.
 */
@Service
public class SamlProviderService implements RelyingPartyRegistrationRepository {

    private static final Logger LOG = LoggerFactory.getLogger(SamlProviderService.class);

    /**
     * ntrloc's own URLs for a provider. Its entity ID is its metadata URL, a common convention. The single logout URL
     * is shared: the signed-in user's session says which provider it's for. These are routes, like a @GetMapping path,
     * and they're registered at each IdP, so they're deliberately not configurable (java:S1075). The metadata path,
     * where ntrloc's entity ID points.
     */
    @SuppressWarnings("java:S1075")
    public static final String METADATA_PATH = "/saml2/metadata/{registrationId}";
    @SuppressWarnings("java:S1075")
    static final String ACS_PATH = "/login/saml2/sso/{registrationId}";
    /** The single logout path, shared by every provider. */
    @SuppressWarnings("java:S1075")
    public static final String SLO_PATH = "/logout/saml2/slo";
    /** Resolved by Spring, per request, to how this server is being reached. */
    private static final String BASE_URL = "{baseUrl}";
    private static final String METADATA_URI_SCHEME = "The metadata URI must start with http:// or https://";

    /**
     * emailAttribute blank: the NameID is the email. displayNameAttribute blank: no display name.
     *
     * @param registrationId the provider's id in ntrloc
     * @param displayName what the login page calls it
     * @param metadataUri where the IdP's metadata is
     * @param emailAttribute the attribute holding a person's email
     * @param displayNameAttribute the attribute holding a person's name
     * @param enabled whether it's offered at sign-in
     */
    public record SamlProvider(String registrationId, String displayName, String metadataUri, String emailAttribute,
                               String displayNameAttribute, boolean enabled) {

        SamlProvider trimmed() {
            return new SamlProvider(trim(registrationId), trim(displayName), trim(metadataUri), trim(emailAttribute),
                    trim(displayNameAttribute), enabled);
        }

        private static String trim(String value) {
            return value == null ? "" : value.trim();
        }
    }

    /**
     * One of ntrloc's key pairs for a provider, as an admin sees it: never the private key.
     *
     * @param role what the key pair is for now
     * @param certificateExpires when its certificate expires
     * @param certificateSubject its certificate's subject
     * @param createdAt when it was added
     */
    public record StoredKey(KeyRole role, Instant certificateExpires, String certificateSubject, OffsetDateTime createdAt) {}

    /**
     * A provider as stored.
     *
     * @param provider the provider
     * @param keys ntrloc's key pairs for it
     * @param updatedAt when it was last saved
     */
    public record StoredSamlProvider(SamlProvider provider, List<StoredKey> keys, OffsetDateTime updatedAt) {}

    /**
     * What a test of metadata found.
     *
     * @param ok whether the metadata could be read
     * @param message what happened, for the admin
     */
    public record TestResult(boolean ok, String message) {}

    private record CachedRegistration(long version, RelyingPartyRegistration registration) {}

    private final SamlProviderStore store;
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
     * @param secrets keeps the private keys
     */
    public SamlProviderService(SamlProviderStore store, SecretStore secrets) {
        this.store = store;
        this.secrets = secrets;
    }

    /**
     * Every provider, as stored.
     *
     * @return the providers
     */
    public List<StoredSamlProvider> list() {
        return store.findAll().stream().map(this::stored).toList();
    }

    /**
     * The providers offered at sign-in.
     *
     * @return the enabled providers
     */
    public List<SamlProvider> enabledProviders() {
        return store.findAll().stream().filter(SamlProviderRecord::enabled).map(SamlProviderService::providerOf).toList();
    }

    /**
     * Whether signing out of ntrloc can also sign this provider's user out of the IdP: the IdP's metadata has a single
     * logout endpoint.
     *
     * @param registrationId the provider's id
     * @return whether it can
     */
    public boolean supportsSingleLogout(String registrationId) {
        RelyingPartyRegistration registration = findByRegistrationId(registrationId);
        return registration != null && registration.getAssertingPartyMetadata().getSingleLogoutServiceLocation() != null;
    }

    /**
     * How a sign-in through this provider finds the person's email and name; empty if it's disabled or gone.
     *
     * @param registrationId the provider's id
     * @return the provider, or empty
     */
    public Optional<SamlProvider> enabledProvider(String registrationId) {
        return store.find(registrationId).filter(SamlProviderRecord::enabled).map(SamlProviderService::providerOf);
    }

    /**
     * Creates a provider, with a generated key pair.
     *
     * @param requested the provider
     * @param updatedBy the admin creating it
     * @return the provider as stored
     */
    @Transactional
    public StoredSamlProvider create(SamlProvider requested, UUID updatedBy) {
        SamlProvider provider = requested.trimmed();
        ProviderRegistrationIds.validate(provider.registrationId());
        validate(provider);
        if (!secrets.canKeep()) {
            throw new IllegalArgumentException("The provider can't be saved: this server has no "
                    + "graph.security.secret.key to encrypt its signing key with");
        }
        try {
            store.insert(rowOf(provider), updatedBy);
            insertKey(provider.registrationId(), KeyRole.ACTIVE, generated(provider.registrationId()));
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("A provider with the registration ID " + provider.registrationId()
                    + " already exists");
        }
        LOG.info("SAML provider {} created by user {}: {}", provider.registrationId(), updatedBy, provider.metadataUri());
        return stored(store.find(provider.registrationId()).orElseThrow());
    }

    /**
     * The registration ID can't change; key pairs change through the key methods below.
     *
     * @param registrationId the provider's id
     * @param requested the provider's new settings
     * @param updatedBy the admin updating it
     * @return the provider as stored
     */
    public StoredSamlProvider update(String registrationId, SamlProvider requested, UUID updatedBy) {
        store.find(registrationId).orElseThrow(() -> new NoSuchProviderException(registrationId));
        SamlProvider provider = new SamlProvider(registrationId, requested.displayName(), requested.metadataUri(),
                requested.emailAttribute(), requested.displayNameAttribute(), requested.enabled()).trimmed();
        validate(provider);
        store.update(rowOf(provider), updatedBy);
        LOG.info("SAML provider {} updated by user {}: {} {}", registrationId, updatedBy,
                provider.enabled() ? "enabled," : "disabled,", provider.metadataUri());
        return stored(store.find(registrationId).orElseThrow());
    }

    // --- Key rotation: add a NEXT key, give the IdP ntrloc's updated metadata, activate it (the old
    // ACTIVE key becomes RETIRING, still decrypting), then retire the old one. ---

    /**
     * Generated when both PEMs are blank, otherwise the admin's own key pair.
     *
     * @param registrationId the provider's id
     * @param privateKeyPem the private key, as PEM
     * @param certificatePem the certificate, as PEM
     * @param updatedBy the admin adding it
     * @return the provider as stored
     */
    @Transactional
    public StoredSamlProvider addNextKey(String registrationId, String privateKeyPem, String certificatePem, UUID updatedBy) {
        requireProvider(registrationId);
        if (keyRow(registrationId, KeyRole.NEXT).isPresent()) {
            throw new IllegalArgumentException("There's already a next key: activate or cancel it first");
        }
        boolean upload = !isBlank(privateKeyPem) || !isBlank(certificatePem);
        SamlCertificates.SigningPair pair = upload
                ? SamlCertificates.uploaded(trimToEmpty(privateKeyPem), trimToEmpty(certificatePem))
                : generated(registrationId);
        insertKey(registrationId, KeyRole.NEXT, pair);
        store.touch(registrationId, updatedBy);
        LOG.info("SAML provider {}: next key {} by user {}", registrationId, upload ? "uploaded" : "generated", updatedBy);
        return stored(requireProvider(registrationId));
    }

    /**
     * Makes the next key pair the active one; the active one becomes retiring.
     *
     * @param registrationId the provider's id
     * @param updatedBy the admin activating it
     * @return the provider as stored
     */
    @Transactional
    public StoredSamlProvider activateNextKey(String registrationId, UUID updatedBy) {
        requireProvider(registrationId);
        if (keyRow(registrationId, KeyRole.NEXT).isEmpty()) {
            throw new IllegalArgumentException("There's no next key to activate");
        }
        store.deleteKey(registrationId, KeyRole.RETIRING).ifPresent(secrets::remove);
        store.moveKey(registrationId, KeyRole.ACTIVE, KeyRole.RETIRING);
        store.moveKey(registrationId, KeyRole.NEXT, KeyRole.ACTIVE);
        store.touch(registrationId, updatedBy);
        LOG.info("SAML provider {}: next key activated by user {}", registrationId, updatedBy);
        return stored(requireProvider(registrationId));
    }

    /**
     * Cancels a NEXT key, or retires a RETIRING one. The ACTIVE key is only ever replaced.
     *
     * @param registrationId the provider's id
     * @param role the key pair's role
     * @param updatedBy the admin removing it
     * @return the provider as stored
     */
    @Transactional
    public StoredSamlProvider removeKey(String registrationId, KeyRole role, UUID updatedBy) {
        requireProvider(registrationId);
        if (role == KeyRole.ACTIVE) {
            throw new IllegalArgumentException("The active key can't be removed: activate a next key to replace it");
        }
        UUID removed = store.deleteKey(registrationId, role)
                .orElseThrow(() -> new IllegalArgumentException("There's no " + role.name().toLowerCase() + " key"));
        secrets.remove(removed);
        store.touch(registrationId, updatedBy);
        LOG.info("SAML provider {}: {} key removed by user {}", registrationId, role.name().toLowerCase(), updatedBy);
        return stored(requireProvider(registrationId));
    }

    /**
     * Deletes a provider, with its key pairs and their secrets.
     *
     * @param registrationId the provider's id
     * @param deletedBy the admin deleting it
     */
    @Transactional
    public void delete(String registrationId, UUID deletedBy) {
        // the provider's keys go with it, by cascade; their secrets go here
        List<SamlKeyRecord> keys = store.findKeys(registrationId);
        if (!store.delete(registrationId)) {
            throw new NoSuchProviderException(registrationId);
        }
        keys.forEach(key -> secrets.remove(key.privateKeySecretId()));
        registrations.remove(registrationId);
        LOG.info("SAML provider {} deleted by user {}", registrationId, deletedBy);
    }

    /**
     * Fetches the IdP's metadata, as a sign-in would. Nothing is saved.
     *
     * @param metadataUri where the IdP's metadata is
     * @return what the test found
     */
    public TestResult test(String metadataUri) {
        String uri = metadataUri == null ? "" : metadataUri.trim();
        if (!uri.startsWith("http://") && !uri.startsWith("https://")) {
            return new TestResult(false, METADATA_URI_SCHEME);
        }
        try {
            RelyingPartyRegistration discovered = RelyingPartyRegistrations.fromMetadataLocation(uri)
                    .registrationId("test").build();
            return new TestResult(true, "Found " + discovered.getAssertingPartyMetadata().getEntityId()
                    + " (signs in at " + discovered.getAssertingPartyMetadata().getSingleSignOnServiceLocation() + ").");
        } catch (RuntimeException e) {
            return new TestResult(false, "Couldn't read SAML metadata from " + uri + ": " + e.getMessage());
        }
    }

    // Spring's SAML login calls this when a sign-in starts, when the IdP's response comes back, and
    // for ntrloc's metadata. The IdP's metadata is fetched once per saved version of a provider, on
    // whichever node first needs it -- which is how a save reaches every node in a cluster. A
    // disabled, deleted, or unreachable provider has no registration, so no one signs in through it.
    @Override
    public RelyingPartyRegistration findByRegistrationId(String registrationId) {
        SamlProviderRecord row = store.find(registrationId).filter(SamlProviderRecord::enabled).orElse(null);
        if (row == null) {
            registrations.remove(registrationId);
            return null;
        }
        CachedRegistration cached = registrations.get(registrationId);
        if (cached != null && cached.version() == row.version()) {
            return cached.registration();
        }
        try {
            // ntrloc signs with its ACTIVE key -- the first signing credential, keys sorting ACTIVE,
            // NEXT, RETIRING. Its metadata also offers the NEXT key, so an IdP can learn it before
            // it's activated, and it decrypts with every key it has, since the IdP may encrypt to
            // any certificate it was given. Encryption is the IdP's choice.
            List<Saml2X509Credential> signing = new ArrayList<>();
            List<Saml2X509Credential> decryption = new ArrayList<>();
            List<SamlKeyRecord> keys = store.findKeys(registrationId).stream()
                    .sorted(Comparator.comparing(SamlKeyRecord::role))
                    .toList();
            for (SamlKeyRecord key : keys) {
                PrivateKey privateKey = SamlCertificates.privateKey(secrets.read(key.privateKeySecretId()));
                X509Certificate certificate = SamlCertificates.certificate(key.certificate());
                if (key.role() != KeyRole.RETIRING) {
                    signing.add(Saml2X509Credential.signing(privateKey, certificate));
                }
                decryption.add(Saml2X509Credential.decryption(privateKey, certificate));
            }
            RelyingPartyRegistration registration = RelyingPartyRegistrations.fromMetadataLocation(row.metadataUri())
                    .registrationId(row.registrationId())
                    .entityId(BASE_URL + METADATA_PATH)
                    .assertionConsumerServiceLocation(BASE_URL + ACS_PATH)
                    .singleLogoutServiceLocation(BASE_URL + SLO_PATH)
                    .singleLogoutServiceResponseLocation(BASE_URL + SLO_PATH)
                    .signingX509Credentials(credentials -> credentials.addAll(signing))
                    .decryptionX509Credentials(credentials -> credentials.addAll(decryption))
                    .build();
            registrations.put(registrationId, new CachedRegistration(row.version(), registration));
            return registration;
        } catch (RuntimeException e) {
            LOG.warn("SAML provider {} can't be used: {}", registrationId, e.getMessage());
            return null;
        }
    }

    private static void validate(SamlProvider provider) {
        if (provider.displayName().isEmpty()) {
            throw new IllegalArgumentException("A display name is required");
        }
        if (!provider.metadataUri().startsWith("http://") && !provider.metadataUri().startsWith("https://")) {
            throw new IllegalArgumentException(METADATA_URI_SCHEME);
        }
    }

    private SamlProviderRecord requireProvider(String registrationId) {
        return store.find(registrationId).orElseThrow(() -> new NoSuchProviderException(registrationId));
    }

    private Optional<SamlKeyRecord> keyRow(String registrationId, KeyRole role) {
        return store.findKeys(registrationId).stream().filter(key -> key.role() == role).findFirst();
    }

    private static SamlCertificates.SigningPair generated(String registrationId) {
        return SamlCertificates.generate("ntrloc SAML " + registrationId);
    }

    private void insertKey(String registrationId, KeyRole role, SamlCertificates.SigningPair pair) {
        if (!secrets.canKeep()) {
            throw new IllegalArgumentException("The key can't be saved: this server has no "
                    + "graph.security.secret.key to encrypt it with");
        }
        store.insertKey(registrationId, role, secrets.keep(pair.privateKeyPem()), pair.certificatePem());
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private static SamlProviderRecord rowOf(SamlProvider provider) {
        return new SamlProviderRecord(provider.registrationId(), provider.displayName(), provider.metadataUri(),
                provider.emailAttribute(), provider.displayNameAttribute(), provider.enabled(), 0, null);
    }

    private static SamlProvider providerOf(SamlProviderRecord row) {
        return new SamlProvider(row.registrationId(), row.displayName(), row.metadataUri(), row.emailAttribute(),
                row.displayNameAttribute(), row.enabled());
    }

    private StoredSamlProvider stored(SamlProviderRecord row) {
        List<StoredKey> keys = store.findKeys(row.registrationId()).stream()
                .map(key -> {
                    X509Certificate certificate = SamlCertificates.certificate(key.certificate());
                    return new StoredKey(key.role(), certificate.getNotAfter().toInstant(),
                            certificate.getSubjectX500Principal().getName(), key.createdAt());
                })
                .toList();
        return new StoredSamlProvider(providerOf(row), keys, row.updatedAt());
    }

    /** Thrown for a provider that doesn't exist. */
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public static class NoSuchProviderException extends RuntimeException {
        NoSuchProviderException(String registrationId) {
            super("No SAML provider " + registrationId);
        }
    }
}
