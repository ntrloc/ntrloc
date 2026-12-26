/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.signin;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/** security_ldap_config's single row. The bind password is a secret, held by its id (SecretStore). */
@Component
public class LdapConfigurationStore {

    /**
     * The stored LDAP configuration.
     *
     * @param enabled whether LDAP sign-in is on
     * @param url the directory's URL
     * @param baseDn the base DN
     * @param bindDn the DN to bind as
     * @param bindPasswordSecretId the bind password's secret, if any
     * @param userSearchBase where users are searched for
     * @param userSearchFilter the filter that finds a user
     * @param emailAttribute the attribute holding a user's email
     * @param displayNameAttribute the attribute holding a user's display name
     * @param version moves on with every save
     * @param updatedAt when it was last saved
     * @param updatedBy who last saved it
     */
    public record LdapConfigurationRecord(boolean enabled, String url, String baseDn, String bindDn,
                                       UUID bindPasswordSecretId, String userSearchBase, String userSearchFilter,
                                       String emailAttribute, String displayNameAttribute,
                                       long version, OffsetDateTime updatedAt, UUID updatedBy) {}

    private static final RowMapper<LdapConfigurationRecord> ROW = (rs, _) -> new LdapConfigurationRecord(
            rs.getBoolean("enabled"),
            rs.getString("url"),
            rs.getString("base_dn"),
            rs.getString("bind_dn"),
            rs.getObject("bind_password_secret_id", UUID.class),
            rs.getString("user_search_base"),
            rs.getString("user_search_filter"),
            rs.getString("email_attribute"),
            rs.getString("display_name_attribute"),
            rs.getLong("version"),
            rs.getObject("updated_at", OffsetDateTime.class),
            rs.getObject("updated_by", UUID.class));

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public LdapConfigurationStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * The stored configuration.
     *
     * @return the configuration, or empty if none is stored
     */
    public Optional<LdapConfigurationRecord> find() {
        return jdbcClient.sql("SELECT * FROM security_ldap_config").query(ROW).optional();
    }

    /**
     * The stored configuration's version.
     *
     * @return the version, or empty if none is stored
     */
    public Optional<Long> findVersion() {
        return jdbcClient.sql("SELECT version FROM security_ldap_config").query(Long.class).optional();
    }

    /**
     * version and updated_at come from the database, not the row passed in.
     *
     * @param row the configuration
     * @param updatedBy who saved it
     */
    public void save(LdapConfigurationRecord row, UUID updatedBy) {
        jdbcClient.sql("""
                        INSERT INTO security_ldap_config (enabled, url, base_dn, bind_dn, bind_password_secret_id,
                            user_search_base, user_search_filter, email_attribute, display_name_attribute, updated_by)
                        VALUES (:enabled, :url, :baseDn, :bindDn, :bindPassword,
                            :userSearchBase, :userSearchFilter, :emailAttribute, :displayNameAttribute, :updatedBy)
                        ON CONFLICT (id) DO UPDATE SET
                            enabled = EXCLUDED.enabled, url = EXCLUDED.url, base_dn = EXCLUDED.base_dn,
                            bind_dn = EXCLUDED.bind_dn, bind_password_secret_id = EXCLUDED.bind_password_secret_id,
                            user_search_base = EXCLUDED.user_search_base, user_search_filter = EXCLUDED.user_search_filter,
                            email_attribute = EXCLUDED.email_attribute,
                            display_name_attribute = EXCLUDED.display_name_attribute,
                            updated_by = EXCLUDED.updated_by, updated_at = NOW(),
                            version = security_ldap_config.version + 1
                        """)
                .param("enabled", row.enabled())
                .param("url", row.url())
                .param("baseDn", row.baseDn())
                .param("bindDn", row.bindDn())
                .param("bindPassword", row.bindPasswordSecretId())
                .param("userSearchBase", row.userSearchBase())
                .param("userSearchFilter", row.userSearchFilter())
                .param("emailAttribute", row.emailAttribute())
                .param("displayNameAttribute", row.displayNameAttribute())
                .param("updatedBy", updatedBy)
                .update();
    }
}
