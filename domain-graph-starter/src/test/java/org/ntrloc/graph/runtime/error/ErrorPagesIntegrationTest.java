/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.error;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Error responses, whatever caused them: a page for a browser, JSON otherwise, each with the request's trace and span
 * ids (the page shows the trace id). A server error never shows what went wrong; a refusal keeps the reason the code
 * gave it.
 */
class ErrorPagesIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String HEX_16 = "[0-9a-f]{16}";
    private static final String HEX_32 = "[0-9a-f]{32}";

    @Autowired
    private WebTestClient webTestClient;

    @Test
    void aPageThatIsntThere_inABrowser_isTheNotFoundPage_withItsPathAndTraceId() {
        String page = webTestClient.get().uri("/no-such-page/<b>here</b>").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .accept(MediaType.TEXT_HTML).exchange()
                .expectStatus().isNotFound().expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
                .expectBody(String.class).returnResult().getResponseBody();

        assertThat(page).contains("<h1>NOT FOUND</h1>", "There&#39;s nothing here.")
                .contains("<p class=\"path\">/no-such-page/%3Cb%3Ehere%3C/b%3E</p>").doesNotContain("<b>here</b>")
                .containsPattern("Trace ID: " + HEX_32);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aServerError_saysNothingOfWhatWentWrong_butGivesItsIds() {
        Map<String, Object> body = webTestClient.get().uri("/api/test-fixture/failing").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isEqualTo(500).expectBody(Map.class).returnResult().getResponseBody();

        assertThat(body).containsEntry("status", 500).containsEntry("path", "/api/test-fixture/failing");
        assertThat((String) body.get("spanId")).matches(HEX_16);
        assertThat((String) body.get("traceId")).matches(HEX_32);
        assertThat((String) body.get("message")).startsWith("Something went wrong on our side.").endsWith("(trace " + body.get("traceId") + ")");
        assertThat(body.toString()).doesNotContain(FailingController.SECRET, "IllegalStateException", "FailingController");
    }

    @Test
    void aServerError_inABrowser_isTheServerErrorPage_withoutWhatWentWrong() {
        String page = webTestClient.get().uri("/api/test-fixture/failing").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .accept(MediaType.TEXT_HTML).exchange()
                .expectStatus().isEqualTo(500).expectBody(String.class).returnResult().getResponseBody();

        assertThat(page).contains("<h1>SERVER ERROR</h1>", "/api/test-fixture/failing").containsPattern("Trace ID: " + HEX_32)
                .doesNotContain(FailingController.SECRET, "IllegalStateException");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aRefusal_keepsTheReasonTheCodeGaveIt() {
        Map<String, Object> body = webTestClient.get().uri("/api/admin/category-decision-pipelines/by-item-type/" + java.util.UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange()
                .expectStatus().isNotFound().expectBody(Map.class).returnResult().getResponseBody();

        assertThat(body).containsEntry("status", 404).containsEntry("message", "No pipeline for this item type");
        assertThat((String) body.get("spanId")).matches(HEX_16);
    }

    @Test
    @SuppressWarnings("unchecked")
    void anIdThatIsntOne_isARefusal_namingTheParameter() {
        Map<String, Object> body = webTestClient.get().uri("/api/admin/schema/item-types/new-item-type-1/revisions")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange()
                .expectStatus().isBadRequest().expectBody(Map.class).returnResult().getResponseBody();

        assertThat(body).containsEntry("status", 400).containsEntry("message", "Not a valid itemTypeId");
    }

    // Answered by an exception handler (the changeset registry's), not /error: the same shape and ids.
    @Test
    @SuppressWarnings("unchecked")
    void aRefusalFromAnExceptionHandler_hasTheSameShape() {
        Map<String, Object> body = webTestClient.get().uri("/api/changesets/" + java.util.UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange()
                .expectStatus().isNotFound().expectBody(Map.class).returnResult().getResponseBody();

        assertThat(body).containsEntry("status", 404).containsEntry("error", "Not Found").containsKeys("message", "path");
        assertThat((String) body.get("traceId")).matches(HEX_32);
    }

    @Test
    void aRefusalFromAnExceptionHandler_inABrowser_isThePage() {
        String page = webTestClient.get().uri("/api/changesets/" + java.util.UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .accept(MediaType.TEXT_HTML).exchange()
                .expectStatus().isNotFound().expectBody(String.class).returnResult().getResponseBody();

        assertThat(page).contains("<h1>NOT FOUND</h1>").containsPattern("Trace ID: " + HEX_32);
    }

    // A status a filter sends itself (an unknown token), with its reason.
    @Test
    @SuppressWarnings("unchecked")
    void aRejectedToken_saysWhy() {
        Map<String, Object> body = webTestClient.get().uri("/api/changesets").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-real-token")
                .exchange().expectStatus().isUnauthorized().expectBody(Map.class).returnResult().getResponseBody();

        assertThat(body).containsEntry("message", "Invalid or expired personal access token");
        assertThat((String) body.get("traceId")).matches(HEX_32);
    }

    @Test
    @SuppressWarnings("unchecked")
    void theAppsOwnIllegalArgument_isARefusal_inItsWords() {
        Map<String, Object> body = webTestClient.get().uri("/api/test-fixture/refusing").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isBadRequest().expectBody(Map.class).returnResult().getResponseBody();

        assertThat(body).containsEntry("message", "Pick a colour first");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aLibrarysIllegalArgument_isAServerError_sayingNothingOfIt() {
        Map<String, Object> body = webTestClient.get().uri("/api/test-fixture/library-refusing").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isEqualTo(500).expectBody(Map.class).returnResult().getResponseBody();

        assertThat(body.toString()).doesNotContain(FailingController.SECRET, "UUID", "Invalid");
        assertThat((String) body.get("message")).startsWith("Something went wrong on our side.");
    }

    @Test
    void eachRequest_hasItsOwnTrace() {
        String first = traceIdOfAMissingPage();
        String second = traceIdOfAMissingPage();

        assertThat(first).matches(HEX_32).isNotEqualTo(second);
    }

    @SuppressWarnings("unchecked")
    private String traceIdOfAMissingPage() {
        Map<String, Object> body = webTestClient.get().uri("/api/no-such-endpoint").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isNotFound().expectBody(Map.class).returnResult().getResponseBody();
        return (String) body.get("traceId");
    }
}
