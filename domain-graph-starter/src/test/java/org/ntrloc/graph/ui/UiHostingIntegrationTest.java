/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * The UIs' addresses: / is the UI at /ui (the bundled default UI here), whose pages are its own below /ui. Nothing else
 * is a page: an unknown address is not found, not a UI.
 */
class UiHostingIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "alice@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Test
    void theRoot_isTheUiAtUi() {
        get("/").expectStatus().isFound().expectHeader().valueEquals(HttpHeaders.LOCATION, "/ui/");
    }

    @Test
    void theUisPages_areItsIndex_withItsMountAsBase() {
        get("/ui/").expectStatus().isOk().expectBody(String.class).value(html -> org.assertj.core.api.Assertions.assertThat(html)
                .contains("<base href=\"/ui/\">"));
        get("/ui/some/page").expectStatus().isOk().expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML);
    }

    @Test
    void anUnknownAddress_isNotFound() {
        get("/nowhere").expectStatus().isNotFound();
        get("/nowhere/at/all").expectStatus().isNotFound();
    }

    @Test
    void anyUser_readsWhichSystemAndEnvironmentThisIs() {
        get("/api/branding").expectStatus().isOk().expectBody()
                .jsonPath("$.name").isEqualTo("domain-graph")
                .jsonPath("$.environment").isEqualTo("test");
    }

    private WebTestClient.ResponseSpec get(String path) {
        return webTestClient.get().uri(path).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(USER)).accept(MediaType.TEXT_HTML, MediaType.ALL)
                .exchange();
    }
}
