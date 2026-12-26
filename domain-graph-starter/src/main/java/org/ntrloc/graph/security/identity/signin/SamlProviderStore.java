/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.signin;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * security_saml_provider and its key pairs (security_saml_provider_key). A key's private key is a secret, held by its
 * id (SecretStore).
 */
@Component
public class SamlProviderStore {

    private static final String PARAM_REGISTRATION_ID = "registrationId";
    private static final String PARAM_ROLE = "role";
    private static final String PROVIDER_ID = "(SELECT id FROM security_saml_provider WHERE registration_id = :registrationId)";

    /** What a key pair is for. */
    public enum KeyRole {
        /** Signs ntrloc's requests and decrypts assertions. */
        ACTIVE,

        /** Added ahead of a rotation: in ntrloc's metadata already, so an IdP can take it up before it's activated. */
        NEXT,

        /** Replaced in a rotation: still decrypts while IdPs catch up, but no longer signs. */
        RETIRING
    }

    /**
     * A stored SAML provider.
     *
     * @param registrationId the provider's id in ntrloc
     * @param displayName what the login page calls it
     * @param metadataUri where the IdP's metadata is
     * @param emailAttribute the attribute holding a person's email
     * @param displayNameAttribute the attribute holding a person's name
     * @param enabled whether it's offered at sign-in
     * @param version moves on with every save
     * @param updatedAt when it was last saved
     */
    public record SamlProviderRecord(String registrationId, String displayName, String metadataUri, String emailAttribute,
                                  String displayNameAttribute, boolean enabled, long version, OffsetDateTime updatedAt) {}

    /**
     * A stored key pair.
     *
     * @param role what it's for now
     * @param privateKeySecretId the private key's secret
     * @param certificate the certificate, as PEM
     * @param createdAt when it was added
     */
    public record SamlKeyRecord(KeyRole role, UUID privateKeySecretId, String certificate, OffsetDateTime createdAt) {}

    private static final RowMapper<SamlProviderRecord> ROW = (rs, _) -> new SamlProviderRecord(
            rs.getString("registration_id"),
            rs.getString("display_name"),
            rs.getString("metadata_uri"),
            rs.getString("email_attribute"),
            rs.getString("display_name_attribute"),
            rs.getBoolean("enabled"),
            rs.getLong("version"),
            rs.getObject("updated_at", OffsetDateTime.class));

    private static final RowMapper<SamlKeyRecord> KEY_ROW = (rs, _) -> new SamlKeyRecord(
            KeyRole.valueOf(rs.getString(PARAM_ROLE)),
            rs.getObject("private_key_secret_id", UUID.class),
            rs.getString("certificate"),
            rs.getObject("created_at", OffsetDateTime.class));

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public SamlProviderStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Every provider.
     *
     * @return the providers, by display name
     */
    public List<SamlProviderRecord> findAll() {
        return jdbcClient.sql("SELECT * FROM security_saml_provider ORDER BY display_name").query(ROW).list();
    }

    /**
     * A provider.
     *
     * @param registrationId the provider's id
     * @return the provider, or empty
     */
    public Optional<SamlProviderRecord> find(String registrationId) {
        return jdbcClient.sql("SELECT * FROM security_saml_provider WHERE registration_id = :registrationId")
                .param(PARAM_REGISTRATION_ID, registrationId)
                .query(ROW)
                .optional();
    }

    /**
     * Stores a new provider.
     *
     * @param row the provider
     * @param updatedBy who created it
     */
    public void insert(SamlProviderRecord row, UUID updatedBy) {
        jdbcClient.sql("""
                        INSERT INTO security_saml_provider (registration_id, display_name, metadata_uri, email_attribute,
                            display_name_attribute, enabled, updated_by)
                        VALUES (:registrationId, :displayName, :metadataUri, :emailAttribute, :displayNameAttribute,
                            :enabled, :updatedBy)
                        """)
                .params(params(row, updatedBy))
                .update();
    }

    /**
     * version and updated_at come from the database.
     *
     * @param row the provider
     * @param updatedBy who updated it
     * @return whether there was such a provider
     */
    public boolean update(SamlProviderRecord row, UUID updatedBy) {
        return jdbcClient.sql("""
                        UPDATE security_saml_provider SET display_name = :displayName, metadata_uri = :metadataUri,
                            email_attribute = :emailAttribute, display_name_attribute = :displayNameAttribute,
                            enabled = :enabled, updated_by = :updatedBy, updated_at = NOW(), version = version + 1
                        WHERE registration_id = :registrationId
                        """)
                .params(params(row, updatedBy))
                .update() == 1;
    }

    /**
     * Deletes a provider; its key pairs go with it.
     *
     * @param registrationId the provider's id
     * @return whether there was such a provider
     */
    public boolean delete(String registrationId) {
        return jdbcClient.sql("DELETE FROM security_saml_provider WHERE registration_id = :registrationId")
                .param(PARAM_REGISTRATION_ID, registrationId)
                .update() == 1;
    }

    // --- Key pairs ---

    /**
     * A provider's key pairs.
     *
     * @param registrationId the provider's id
     * @return the key pairs, oldest first
     */
    public List<SamlKeyRecord> findKeys(String registrationId) {
        return jdbcClient.sql("SELECT * FROM security_saml_provider_key WHERE provider_id = " + PROVIDER_ID
                        + " ORDER BY created_at")
                .param(PARAM_REGISTRATION_ID, registrationId)
                .query(KEY_ROW)
                .list();
    }

    /**
     * Stores a key pair.
     *
     * @param registrationId the provider's id
     * @param role what it's for
     * @param privateKeySecretId the private key's secret
     * @param certificate the certificate, as PEM
     */
    public void insertKey(String registrationId, KeyRole role, UUID privateKeySecretId, String certificate) {
        jdbcClient.sql("INSERT INTO security_saml_provider_key (provider_id, role, private_key_secret_id, certificate) "
                        + "VALUES (" + PROVIDER_ID + ", :role, :privateKey, :certificate)")
                .param(PARAM_REGISTRATION_ID, registrationId)
                .param(PARAM_ROLE, role.name())
                .param("privateKey", privateKeySecretId)
                .param("certificate", certificate)
                .update();
    }

    /**
     * The removed key's private key secret, for its owner to remove; empty if there was no such key.
     *
     * @param registrationId the provider's id
     * @param role the key pair's role
     * @return the private key's secret, or empty
     */
    public Optional<UUID> deleteKey(String registrationId, KeyRole role) {
        return jdbcClient.sql("DELETE FROM security_saml_provider_key WHERE provider_id = " + PROVIDER_ID
                        + " AND role = :role RETURNING private_key_secret_id")
                .param(PARAM_REGISTRATION_ID, registrationId)
                .param(PARAM_ROLE, role.name())
                .query(UUID.class)
                .optional();
    }

    /**
     * Gives the key pair in one role another.
     *
     * @param registrationId the provider's id
     * @param from its role now
     * @param to its new role
     */
    public void moveKey(String registrationId, KeyRole from, KeyRole to) {
        jdbcClient.sql("UPDATE security_saml_provider_key SET role = :to WHERE provider_id = " + PROVIDER_ID + " AND role = :from")
                .param(PARAM_REGISTRATION_ID, registrationId)
                .param("from", from.name())
                .param("to", to.name())
                .update();
    }

    /**
     * A key change is a change to the provider, so each node rebuilds its registration.
     *
     * @param registrationId the provider's id
     * @param updatedBy who changed its keys
     */
    public void touch(String registrationId, UUID updatedBy) {
        jdbcClient.sql("""
                        UPDATE security_saml_provider SET updated_by = :updatedBy, updated_at = NOW(), version = version + 1
                        WHERE registration_id = :registrationId
                        """)
                .param(PARAM_REGISTRATION_ID, registrationId)
                .param("updatedBy", updatedBy)
                .update();
    }

    private static Map<String, Object> params(SamlProviderRecord row, UUID updatedBy) {
        Map<String, Object> params = new HashMap<>();
        params.put(PARAM_REGISTRATION_ID, row.registrationId());
        params.put("displayName", row.displayName());
        params.put("metadataUri", row.metadataUri());
        params.put("emailAttribute", row.emailAttribute());
        params.put("displayNameAttribute", row.displayNameAttribute());
        params.put("enabled", row.enabled());
        params.put("updatedBy", updatedBy);
        return params;
    }
}
