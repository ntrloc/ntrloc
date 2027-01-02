/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.enforcement;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.security.BrowserSession;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;

/**
 * CSRF protection (SecurityConfig): a write made with the session cookie, which any site can make the browser send,
 * goes through only with the token ntrloc set in its CSRF cookie, sent back as the X-XSRF-TOKEN header or a
 * form's _csrf field. A request carrying its own credentials needs none. Writes here: creating a personal access token.
 */
class CsrfProtectionIntegrationTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "s3cret!";
    private static final Map<String, Object> NEW_TOKEN = Map.of("name", "from a script");

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    @Test
    void aWriteWithTheSessionAlone_isRefused_andChangesNothing() {
        BrowserSession browser = signedIn(createUser());

        webTestClient.post().uri("/api/pat").cookie(BrowserSession.SESSION_COOKIE, browser.session()).bodyValue(NEW_TOKEN).exchange()
                .expectStatus().isForbidden();

        assertThat(tokens(browser)).isEmpty();
    }

    @Test
    void aWriteWithTheToken_goesThrough() {
        BrowserSession browser = signedIn(createUser());

        browser.on(webTestClient.post().uri("/api/pat")).bodyValue(NEW_TOKEN).exchange().expectStatus().is2xxSuccessful();

        assertThat(tokens(browser)).hasSize(1);
    }

    // Another site can't read ntrloc's cookie, so it can only guess: a header that isn't the cookie's value is refused.
    @Test
    void aHeaderThatIsntTheCookiesToken_isRefused() {
        BrowserSession browser = signedIn(createUser());

        webTestClient.post().uri("/api/pat").cookie(BrowserSession.SESSION_COOKIE, browser.session())
                .cookie(BrowserSession.CSRF_COOKIE, browser.csrf()).header(BrowserSession.CSRF_HEADER, "guessed")
                .bodyValue(NEW_TOKEN).exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void aRequestWithItsOwnCredentials_needsNoToken() {
        String email = createUser();

        webTestClient.post().uri("/api/pat").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email)).bodyValue(NEW_TOKEN).exchange()
                .expectStatus().is2xxSuccessful();
    }

    @Test
    void signingIn_needsTheTokenItsPageCarries() {
        String email = createUser();

        var refused = webTestClient.post().uri("/login")
                .body(BodyInserters.fromFormData("username", email).with("password", PASSWORD)).exchange()
                .expectStatus().isForbidden().returnResult(Void.class);

        assertThat(refused.getResponseCookies().getFirst(BrowserSession.SESSION_COOKIE)).as("no session").isNull();
        assertThat(BrowserSession.submitSignIn(webTestClient, email, PASSWORD).getResponseHeaders().getFirst(HttpHeaders.LOCATION))
                .doesNotContain("error");
    }

    // So another site can't sign someone out by linking to it.
    @Test
    void signingOut_isAPostWithTheToken() {
        BrowserSession browser = signedIn(createUser());

        webTestClient.get().uri("/logout").cookie(BrowserSession.SESSION_COOKIE, browser.session()).exchange();
        me(browser).expectStatus().isOk();
        webTestClient.post().uri("/logout").cookie(BrowserSession.SESSION_COOKIE, browser.session()).exchange().expectStatus().isForbidden();
        me(browser).expectStatus().isOk();

        browser.signOut(webTestClient).expectStatus().is3xxRedirection();
        me(browser).expectStatus().is3xxRedirection();
    }

    private String createUser() {
        var user = userStore.createUser("CSRF User", "csrf-" + UUID.randomUUID() + "@example.com", false);
        userStore.createLocalCredentials(user.id(), "{bcrypt}" + new BCryptPasswordEncoder().encode(PASSWORD));
        return user.email();
    }

    private BrowserSession signedIn(String email) {
        var signIn = BrowserSession.submitSignIn(webTestClient, email, PASSWORD);
        return BrowserSession.of(webTestClient, signIn.getResponseCookies().getFirst(BrowserSession.SESSION_COOKIE));
    }

    private WebTestClient.ResponseSpec me(BrowserSession browser) {
        return webTestClient.get().uri("/api/account/me").cookie(BrowserSession.SESSION_COOKIE, browser.session()).exchange();
    }

    private List<?> tokens(BrowserSession browser) {
        return webTestClient.get().uri("/api/pat").cookie(BrowserSession.SESSION_COOKIE, browser.session()).exchange()
                .expectStatus().isOk().expectBody(List.class).returnResult().getResponseBody();
    }
}
