/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.KeyPair;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * This domain's name and URL for peers, set by an admin on the Peering screen (PeeringSelfService). The test domain
 * starts with neither: peering is there, but no peer can be set up until both are.
 */
class PeeringSelfIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String NAME = "Warehouse";
    private static final String URL = "https://warehouse.example.com";

    @Autowired
    private WebTestClient webTestClient;

    // Each test starts with neither, as the domain did.
    @BeforeEach
    void unset() {
        admin(webTestClient.delete().uri("/api/admin/peering/self")).exchange();
    }

    @Test
    void withoutANameAndUrl_noPeerCanBeSetUp_eitherWay() {
        Map<String, Object> overview = overview();
        assertThat(overview.get("domain")).isNull();
        assertThat(overview.get("url")).isNull();

        admin(webTestClient.post().uri("/api/admin/peering/outbound")).bodyValue(Map.of("url", "https://peer.example.com", "lends", java.util.List.of()))
                .exchange().expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.message").isEqualTo("Set this domain's name and URL on the Peering screen first");
        askedBy("Stranger").expectStatus().isEqualTo(409);
        webTestClient.get().uri("/peering/v1/about").exchange().expectStatus().isNotFound();
    }

    @Test
    void onceSet_thePeeringScreenAndPeersSeeThem() {
        save(NAME, URL + "/").expectStatus().isOk().expectBody()
                .jsonPath("$.name").isEqualTo(NAME)
                .jsonPath("$.url").isEqualTo(URL); // without the trailing slash

        assertThat(overview()).containsEntry("domain", NAME).containsEntry("url", URL).containsEntry("removable", true);
        webTestClient.get().uri("/peering/v1/about").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.name").isEqualTo(NAME);
    }

    @Test
    void aNameAndAnHttpUrl_areNeeded() {
        save(" ", URL).expectStatus().isBadRequest();
        save(NAME, "warehouse.example.com").expectStatus().isBadRequest();
        save(NAME, "ftp://warehouse.example.com").expectStatus().isBadRequest();

        assertThat(overview().get("domain")).isNull();
    }

    @Test
    void withNoPeers_theyCanBeRemoved() {
        save(NAME, URL).expectStatus().isOk();

        admin(webTestClient.delete().uri("/api/admin/peering/self")).exchange().expectStatus().isNoContent();

        assertThat(overview().get("domain")).isNull();
    }

    // A relationship asked of this domain is open until it's decided: its source knows this domain by them.
    @Test
    void whileARelationshipIsOpen_theyCanBeChanged_butNotRemoved() {
        save(NAME, URL).expectStatus().isOk();
        UUID asked = UUID.fromString(String.valueOf(askedBy("Shop").expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("relationshipId")));
        assertThat(overview()).containsEntry("removable", false);

        admin(webTestClient.delete().uri("/api/admin/peering/self")).exchange().expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.message").isEqualTo("This domain's name and URL can be changed but not removed while it has peers");
        save("Main warehouse", "https://main.example.com").expectStatus().isOk();
        assertThat(overview()).containsEntry("domain", "Main warehouse");

        admin(webTestClient.post().uri("/api/admin/peering/inbound/" + asked + "/reject")).exchange().expectStatus().isOk();
        admin(webTestClient.delete().uri("/api/admin/peering/self")).exchange().expectStatus().isNoContent();
    }

    @Test
    void onlyAnAdmin_setsThem() {
        webTestClient.put().uri("/api/admin/peering/self").header(HttpHeaders.AUTHORIZATION, bearerTokenFor("carol@example.com"))
                .contentType(MediaType.APPLICATION_JSON).bodyValue(Map.of("name", NAME, "url", URL))
                .exchange().expectStatus().isForbidden();
    }

    private WebTestClient.ResponseSpec save(String name, String url) {
        return admin(webTestClient.put().uri("/api/admin/peering/self")).contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("name", name, "url", url)).exchange();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> overview() {
        return admin(webTestClient.get().uri("/api/admin/peering")).exchange().expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();
    }

    /** Another domain asking for a relationship, as any would: signed with the key it sends. */
    private WebTestClient.ResponseSpec askedBy(String name) {
        KeyPair keys = RequestSigning.generateKeyPair();
        String body = "{\"name\":\"" + name + "\",\"publicKey\":\"" + RequestSigning.encode(keys.getPublic()) + "\"}";
        Instant now = Instant.now();
        return webTestClient.post().uri("/peering/v1/requests").contentType(MediaType.APPLICATION_JSON)
                .header(RequestSigning.TIMESTAMP_HEADER, Long.toString(now.toEpochMilli()))
                .header(RequestSigning.SIGNATURE_HEADER, RequestSigning.sign(keys.getPrivate(), RequestSigning.REQUEST_SUBJECT, now, body))
                .bodyValue(body).exchange();
    }

    private <S extends WebTestClient.RequestHeadersSpec<?>> S admin(S request) {
        request.header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN));
        return request;
    }
}
