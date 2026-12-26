/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.signin;

import org.ntrloc.graph.security.BrowserSession;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.TestDatabases;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseCookie;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * LDAP login with auto-provisioning off: the directory checks the password, and the entry's email must already belong
 * to an ntrloc account, or the login is rejected. Each test uses its own directory entry (see
 * ldap/test-directory.ldif), so none depends on another's account.
 */
class LdapLoginIntegrationTest extends AbstractLdapIntegrationTest {

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        TestDatabases.registerFresh(registry, "LdapLoginIntegrationTest");
        registry.add("graph.security.identity.auto-provision.enabled", () -> "false");
    }

    @Autowired
    private UserStore userStore;

    @Test
    void aUserWithAnNtrlocAccount_logsInThroughLdapAsThatAccount() {
        var account = userStore.createUser("Existing User", "existing.user@example.org", false);

        ResponseCookie session = logIn("existing.user", LDAP_PASSWORD);

        assertThat(me(session)).containsEntry("email", account.email()).containsEntry("displayName", "Existing User");
    }

    @Test
    void theDirectorysEmail_matchesTheNtrlocAccountIgnoringCase() {
        userStore.createUser("Mixed Case", "mixed.case@example.org", false);

        ResponseCookie session = logIn("mixed.case", LDAP_PASSWORD);

        assertThat(me(session)).containsEntry("email", "mixed.case@example.org");
    }

    @Test
    void aUserWithoutAnNtrlocAccount_isRejected_andNoAccountIsCreated() {
        assertLoginFails("unprovisioned.user", LDAP_PASSWORD);

        assertThat(userStore.findUserByEmail("unprovisioned.user@example.org")).isEmpty();
    }

    @Test
    void aWrongLdapPassword_isRejected() {
        assertLoginFails("existing.user", "wrong-password");
    }

    @Test
    void anEntryWithoutAnEmail_isRejected() {
        assertLoginFails("no.mail", LDAP_PASSWORD);
    }

    // Admin comes from the ntrloc account, never from the directory.
    @Test
    void anNtrlocAdmin_canOpenTheAdminUi_afterAnLdapLogin() {
        userStore.createUser("Admin User", "admin.user@example.org", true);

        getAdminPage(logIn("admin.user", LDAP_PASSWORD)).expectStatus().isOk();
    }

    @Test
    void aNonAdmin_isForbiddenFromTheAdminUi_afterAnLdapLogin() {
        userStore.createUser("Plain User", "plain.user@example.org", false);

        getAdminPage(logIn("plain.user", LDAP_PASSWORD)).expectStatus().isForbidden();
    }

    @Test
    void aLocalAccount_stillLogsInWithLdapEnabled() {
        String email = "local-" + UUID.randomUUID() + "@example.com";
        var user = userStore.createUser("Local User", email, false);
        userStore.createLocalCredentials(user.id(), "{bcrypt}" + new BCryptPasswordEncoder().encode("local-secret"));

        assertThat(me(logIn(email, "local-secret"))).containsEntry("email", email);
    }

    // Only an OIDC sign-in is also signed out of its provider; an LDAP one just ends the session.
    @Test
    void loggingOut_endsTheSession_andReturnsToTheLoginPage() {
        userStore.findUserByEmail("resync.user@example.org")
                .orElseGet(() -> userStore.createUser("Resync User", "resync.user@example.org", false));
        ResponseCookie session = logIn("resync.user", LDAP_PASSWORD);

        BrowserSession.of(webTestClient, session).signOut(webTestClient)
                .expectStatus().is3xxRedirection()
                .expectHeader().value("Location", location -> assertThat(location).endsWith("/login"));
        webTestClient.get().uri("/api/account/me").cookie(session.getName(), session.getValue()).exchange()
                .expectStatus().is3xxRedirection();
    }
}
