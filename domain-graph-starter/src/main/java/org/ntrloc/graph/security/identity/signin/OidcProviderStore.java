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

/** security_oidc_provider. The client secret is a secret, held by its id (SecretStore). */
@Component
public class OidcProviderStore {

    private static final String PARAM_REGISTRATION_ID = "registrationId";

    /**
     * A stored OIDC provider.
     *
     * @param registrationId the provider's id in ntrloc
     * @param displayName what the login page calls it
     * @param issuerUri the provider's issuer
     * @param clientId ntrloc's client id at the provider
     * @param clientSecretId the client secret's secret
     * @param scopes the scopes asked for
     * @param enabled whether it's offered at sign-in
     * @param version moves on with every save
     * @param updatedAt when it was last saved
     */
    public record OidcProviderRecord(String registrationId, String displayName, String issuerUri, String clientId,
                                  UUID clientSecretId, String scopes, boolean enabled,
                                  long version, OffsetDateTime updatedAt) {}

    private static final RowMapper<OidcProviderRecord> ROW = (rs, _) -> new OidcProviderRecord(
            rs.getString("registration_id"),
            rs.getString("display_name"),
            rs.getString("issuer_uri"),
            rs.getString("client_id"),
            rs.getObject("client_secret_id", UUID.class),
            rs.getString("scopes"),
            rs.getBoolean("enabled"),
            rs.getLong("version"),
            rs.getObject("updated_at", OffsetDateTime.class));

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public OidcProviderStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Every provider.
     *
     * @return the providers, by display name
     */
    public List<OidcProviderRecord> findAll() {
        return jdbcClient.sql("SELECT * FROM security_oidc_provider ORDER BY display_name").query(ROW).list();
    }

    /**
     * A provider.
     *
     * @param registrationId the provider's id
     * @return the provider, or empty
     */
    public Optional<OidcProviderRecord> find(String registrationId) {
        return jdbcClient.sql("SELECT * FROM security_oidc_provider WHERE registration_id = :registrationId")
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
    public void insert(OidcProviderRecord row, UUID updatedBy) {
        jdbcClient.sql("""
                        INSERT INTO security_oidc_provider (registration_id, display_name, issuer_uri, client_id,
                            client_secret_id, scopes, enabled, updated_by)
                        VALUES (:registrationId, :displayName, :issuerUri, :clientId, :clientSecret, :scopes, :enabled,
                            :updatedBy)
                        """)
                .params(params(row, updatedBy))
                .update();
    }

    /**
     * version and updated_at come from the database, not the row passed in.
     *
     * @param row the provider
     * @param updatedBy who updated it
     * @return whether there was such a provider
     */
    public boolean update(OidcProviderRecord row, UUID updatedBy) {
        return jdbcClient.sql("""
                        UPDATE security_oidc_provider SET display_name = :displayName, issuer_uri = :issuerUri,
                            client_id = :clientId, client_secret_id = :clientSecret, scopes = :scopes,
                            enabled = :enabled, updated_by = :updatedBy, updated_at = NOW(), version = version + 1
                        WHERE registration_id = :registrationId
                        """)
                .params(params(row, updatedBy))
                .update() == 1;
    }

    /**
     * Deletes a provider.
     *
     * @param registrationId the provider's id
     * @return whether there was such a provider
     */
    public boolean delete(String registrationId) {
        return jdbcClient.sql("DELETE FROM security_oidc_provider WHERE registration_id = :registrationId")
                .param(PARAM_REGISTRATION_ID, registrationId)
                .update() == 1;
    }

    private static Map<String, Object> params(OidcProviderRecord row, UUID updatedBy) {
        Map<String, Object> params = new HashMap<>();
        params.put(PARAM_REGISTRATION_ID, row.registrationId());
        params.put("displayName", row.displayName());
        params.put("issuerUri", row.issuerUri());
        params.put("clientId", row.clientId());
        params.put("clientSecret", row.clientSecretId());
        params.put("scopes", row.scopes());
        params.put("enabled", row.enabled());
        params.put("updatedBy", updatedBy);
        return params;
    }
}
