/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.secret;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.security.identity.signin.LdapConfigurationService;
import org.ntrloc.graph.security.identity.signin.LdapConfigurationService.LdapSettings;
import org.ntrloc.graph.security.identity.signin.OidcProviderService;
import org.ntrloc.graph.security.identity.signin.OidcProviderService.OidcProvider;
import org.ntrloc.graph.security.identity.signin.SamlProviderService;
import org.ntrloc.graph.security.identity.signin.SamlProviderService.SamlProvider;
import org.ntrloc.graph.security.identity.signin.SamlProviderStore.KeyRole;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

// Every secret has exactly one owner (docs/ntrloc-package-structure-plan.md §6.4): whatever keeps a secret holds it,
// a replaced one goes, and an owner removed takes its secrets with it. Peering's keys are checked with its store
// (PeeringRelationshipStoreTest).
class SecretOwnershipIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LdapConfigurationService ldap;

    @Autowired
    private OidcProviderService oidc;

    @Autowired
    private SamlProviderService saml;

    @Autowired
    private UserStore users;

    @Autowired
    private JdbcClient jdbc;

    private UUID admin;

    @BeforeEach
    void setUp() {
        admin = users.findUserByEmail("root@example.com").orElseThrow().id();
    }

    @Test
    void theLdapBindPassword_isOneSecret_replacedWhenChanged_andGoneWhenTheBindIsAnonymous() {
        LdapSettings bound = new LdapSettings(false, "ldap://localhost:389", "dc=example,dc=com", "cn=reader", "ou=people",
                "(uid={0})", "mail", "displayName");
        int before = TestSecrets.count(jdbc);

        ldap.save(bound, "first", admin);
        ldap.save(bound, "second", admin);
        assertThat(TestSecrets.count(jdbc)).isEqualTo(before + 1);
        assertEveryOneHasOneOwner();

        ldap.save(new LdapSettings(false, "ldap://localhost:389", "dc=example,dc=com", "", "ou=people", "(uid={0})", "mail",
                "displayName"), null, admin);
        assertThat(TestSecrets.count(jdbc)).isEqualTo(before);
    }

    @Test
    void anOidcClientSecret_isReplacedWhenChanged_andGoesWithItsProvider() {
        OidcProvider provider = new OidcProvider("ownership-oidc", "Ownership", "https://issuer.example.com", "client", "openid email", false);
        int before = TestSecrets.count(jdbc);

        oidc.create(provider, "first", admin);
        oidc.update("ownership-oidc", provider, "second", admin);
        assertThat(TestSecrets.count(jdbc)).isEqualTo(before + 1);
        assertEveryOneHasOneOwner();

        oidc.delete("ownership-oidc", admin);
        assertThat(TestSecrets.count(jdbc)).isEqualTo(before);
    }

    @Test
    void samlPrivateKeys_followTheirKeysThroughARotation_andGoWithTheirProvider() {
        SamlProvider provider = new SamlProvider("ownership-saml", "Ownership", "https://idp.example.com/metadata", "email", "name", false);
        int before = TestSecrets.count(jdbc);

        saml.create(provider, admin);
        saml.addNextKey("ownership-saml", null, null, admin);
        saml.activateNextKey("ownership-saml", admin);
        assertThat(TestSecrets.count(jdbc)).as("active and retiring").isEqualTo(before + 2);
        assertEveryOneHasOneOwner();

        saml.removeKey("ownership-saml", KeyRole.RETIRING, admin);
        assertThat(TestSecrets.count(jdbc)).isEqualTo(before + 1);

        saml.delete("ownership-saml", admin);
        assertThat(TestSecrets.count(jdbc)).isEqualTo(before);
    }

    private void assertEveryOneHasOneOwner() {
        assertThat(TestSecrets.withoutExactlyOneOwner(jdbc)).isEmpty();
    }
}
