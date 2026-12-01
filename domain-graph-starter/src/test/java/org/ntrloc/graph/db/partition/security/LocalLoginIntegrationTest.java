package org.ntrloc.graph.db.partition.security;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Submits the real /login form: a local account signs in with its email, in any case. Success
// redirects to the app root; every kind of failure redirects the same way, to /login?error.
class LocalLoginIntegrationTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "s3cret!";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    @Autowired
    private JdbcClient jdbcClient;

    private String createLocalUser() {
        String email = "Login.User-" + UUID.randomUUID() + "@Example.com";
        var user = userStore.createUser("Login User", email, false);
        userStore.createLocalCredentials(user.id(), "{bcrypt}" + new BCryptPasswordEncoder().encode(PASSWORD));
        return email;
    }

    private WebTestClient.ResponseSpec submitLogin(String username, String password) {
        return webTestClient.post().uri("/login")
                .body(BodyInserters.fromFormData("username", username).with("password", password))
                .exchange();
    }

    @Test
    void signingInWithTheEmail_succeeds() {
        String email = createLocalUser();

        submitLogin(email, PASSWORD)
                .expectStatus().is3xxRedirection()
                .expectHeader().value(HttpHeaders.LOCATION, location -> assertThat(location).doesNotContain("error"));
    }

    // What a request before signing in leaves behind for signing in to lead back to: its session's cookies, and
    // where it was sent to sign in.
    private MultiValueMap<String, String> askBeforeSigningIn(String path, String accept) {
        var result = webTestClient.get().uri(path).header(HttpHeaders.ACCEPT, accept).exchange()
                .expectStatus().is3xxRedirection()
                .expectHeader().value(HttpHeaders.LOCATION, location -> assertThat(location).endsWith("/login"))
                .returnResult(Void.class);
        MultiValueMap<String, String> cookies = new LinkedMultiValueMap<>();
        result.getResponseCookies().forEach((name, values) -> cookies.add(name, values.getFirst().getValue()));
        return cookies;
    }

    private String whereSigningInLeads(MultiValueMap<String, String> cookies, String email) {
        return webTestClient.post().uri("/login").cookies(c -> c.addAll(cookies))
                .body(BodyInserters.fromFormData("username", email).with("password", PASSWORD))
                .exchange()
                .expectStatus().is3xxRedirection()
                .returnResult(Void.class).getResponseHeaders().getFirst(HttpHeaders.LOCATION);
    }

    @Test
    void signingIn_leadsBackToThePageAskedForBeforeIt() {
        String email = createLocalUser();

        var cookies = askBeforeSigningIn("/admin/somewhere", "text/html,application/xhtml+xml");

        assertThat(whereSigningInLeads(cookies, email)).contains("/admin/somewhere");
    }

    // The admin UI keeps calling the API while its session lapses; signing in mustn't land on that JSON.
    @Test
    void signingIn_neverLeadsToAnApiCallMadeBeforeIt() {
        String email = createLocalUser();

        var cookies = askBeforeSigningIn("/api/admin/roles", "*/*");

        assertThat(whereSigningInLeads(cookies, email)).doesNotContain("/api/");
    }

    @Test
    void signingInWithTheEmailInADifferentCase_succeeds() {
        String email = createLocalUser();

        submitLogin(email.toLowerCase(), PASSWORD)
                .expectStatus().is3xxRedirection()
                .expectHeader().value(HttpHeaders.LOCATION, location -> assertThat(location).doesNotContain("error"));
    }

    @Test
    void signingInWithAWrongPassword_fails() {
        String email = createLocalUser();

        submitLogin(email, "wrong")
                .expectStatus().is3xxRedirection()
                .expectHeader().value(HttpHeaders.LOCATION, location -> assertThat(location).endsWith("/login?error"));
    }

    private void assertLoginFails(String username, String password) {
        submitLogin(username, password)
                .expectStatus().is3xxRedirection()
                .expectHeader().value(HttpHeaders.LOCATION, location -> assertThat(location).endsWith("/login?error"));
    }

    @Test
    void signingInWithAnUnknownEmail_fails() {
        assertLoginFails("nobody-" + UUID.randomUUID() + "@example.com", PASSWORD);
    }

    @Test
    void signingInAsAUserWithoutLocalCredentials_fails() {
        var user = userStore.createUser("No Local Login", "no-local-" + UUID.randomUUID() + "@example.com", false);

        assertLoginFails(user.email(), PASSWORD);
    }

    @Test
    void signingInToAnInactiveAccount_failsEvenWithTheRightPassword() {
        String email = createLocalUser();
        jdbcClient.sql("""
                UPDATE security_local_credentials SET active = FALSE
                WHERE user_id = (SELECT id FROM security_user WHERE email = :email)
                """).param("email", email).update();

        assertLoginFails(email, PASSWORD);
    }
}
