/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.enforcement;

import org.ntrloc.graph.security.BrowserSession;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SecurityConfig's admin-only rule for the admin UI (/admin/**) must follow security_user.is_admin for every way of
 * logging in -- a personal access token and a local login session alike -- since admin is only ever granted from within
 * ntrloc.
 */
class AdminAccessIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN_UI_PAGE = "/admin/index.html";
    private static final String PASSWORD = "s3cret!";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    private UserStore.UserRecord createUser(boolean isAdmin) {
        var user = userStore.createUser("Admin Access User", "admin-access-" + UUID.randomUUID() + "@example.com", isAdmin);
        userStore.createLocalCredentials(user.id(), "{bcrypt}" + new BCryptPasswordEncoder().encode(PASSWORD));
        return user;
    }

    private WebTestClient.ResponseSpec getWithToken(String page, String email) {
        return webTestClient.get().uri(page)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email))
                .exchange();
    }

    private WebTestClient.ResponseSpec getWithSession(String page, ResponseCookie session) {
        return webTestClient.get().uri(page).cookie(session.getName(), session.getValue()).exchange();
    }

    /** Signs in through the real /login form and returns the resulting session cookie. */
    private ResponseCookie logIn(String email) {
        ResponseCookie session = BrowserSession.submitSignIn(webTestClient, email, PASSWORD).getResponseCookies().getFirst(BrowserSession.SESSION_COOKIE);
        assertThat(session).isNotNull();
        return session;
    }

    private void setAdmin(UserStore.UserRecord user, boolean isAdmin) {
        webTestClient.put().uri("/api/admin/users/" + user.id())
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("displayName", user.displayName(), "email", user.email(),
                        "role", isAdmin ? "ADMIN" : "USER"))
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void anAdminsToken_canOpenTheAdminUi() {
        var admin = createUser(true);

        getWithToken(ADMIN_UI_PAGE, admin.email()).expectStatus().isOk();
    }

    @Test
    void aRegularUsersToken_isForbiddenFromTheAdminUi() {
        var user = createUser(false);

        getWithToken(ADMIN_UI_PAGE, user.email()).expectStatus().isForbidden();
    }

    @Test
    void anAdminsLoginSession_canOpenTheAdminUi() {
        var admin = createUser(true);

        getWithSession(ADMIN_UI_PAGE, logIn(admin.email())).expectStatus().isOk();
    }

    @Test
    void aRegularUsersLoginSession_isForbiddenFromTheAdminUi() {
        var user = createUser(false);

        getWithSession(ADMIN_UI_PAGE, logIn(user.email())).expectStatus().isForbidden();
    }

    // A token re-resolves its user on every request, so a change an admin makes applies to the
    // very next request made with it.
    @Test
    void aTokensAdminAccess_followsPromotionAndDemotionByAnAdmin() {
        var user = createUser(false);
        getWithToken(ADMIN_UI_PAGE, user.email()).expectStatus().isForbidden();

        setAdmin(user, true);
        getWithToken(ADMIN_UI_PAGE, user.email()).expectStatus().isOk();

        setAdmin(user, false);
        getWithToken(ADMIN_UI_PAGE, user.email()).expectStatus().isForbidden();
    }

    @Test
    void anAnonymousRequest_isSentToTheLoginPage() {
        webTestClient.get().uri(ADMIN_UI_PAGE)
                .exchange()
                .expectStatus().is3xxRedirection()
                .expectHeader().value(HttpHeaders.LOCATION, location -> assertThat(location).endsWith("/login"));
    }
}
