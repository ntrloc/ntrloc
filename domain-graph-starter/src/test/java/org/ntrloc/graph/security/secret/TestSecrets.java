/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.secret;

import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.UUID;

/** A SecretStore for tests that build their stores without Spring. Lives in this package for the access. */
public final class TestSecrets {

    private static final String KEY = "Sghf3zoi5J8HWMXMLRrt3pfmY28x6gFncKH+qVW+iEM=";

    private TestSecrets() {
    }

    public static SecretStore store(JdbcClient jdbc) {
        SecretProperties properties = new SecretProperties();
        properties.setKey(KEY);
        return new SecretStore(jdbc, new SecretCipher(properties));
    }

    /** Secrets held by no owner, or by more than one: each should have exactly one (plan §6.4). */
    public static List<UUID> withoutExactlyOneOwner(JdbcClient jdbc) {
        return jdbc.sql("""
                SELECT s.id FROM secret s WHERE
                    (SELECT count(*) FROM security_ldap_config WHERE bind_password_secret_id = s.id)
                  + (SELECT count(*) FROM security_oidc_provider WHERE client_secret_id = s.id)
                  + (SELECT count(*) FROM security_saml_provider_key WHERE private_key_secret_id = s.id)
                  + (SELECT count(*) FROM peering_outbound WHERE private_key_secret_id = s.id)
                  + (SELECT count(*) FROM peering_inbound WHERE target_private_key_secret_id = s.id) <> 1
                """).query(UUID.class).list();
    }

    public static int count(JdbcClient jdbc) {
        return jdbc.sql("SELECT count(*) FROM secret").query(Integer.class).single();
    }
}
