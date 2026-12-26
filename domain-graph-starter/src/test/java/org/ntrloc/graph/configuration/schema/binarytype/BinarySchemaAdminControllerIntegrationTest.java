/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The binary schema for the admin UI, to admins only: what a binary link can accept (every binary type and trait, by
 * name), and the binary links a binary type has.
 */
class BinarySchemaAdminControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired private WebTestClient webTestClient;
    @Autowired private UserStore userStore;

    @Test
    void anAdmin_getsEveryBinaryTypeAndTrait() {
        List<Map<String, Object>> acceptable = webTestClient.get().uri("/api/admin/binary-schema/acceptable")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com")).exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<Map<String, Object>>>() {}).returnResult().getResponseBody();

        assertThat(acceptable).anySatisfy(a -> assertThat(a).containsEntry("name", "image").containsEntry("kind", "TYPE"));
        assertThat(acceptable).anySatisfy(a -> assertThat(a).containsEntry("kind", "TRAIT"));
    }

    @Test
    void anAdmin_getsTheBinaryLinksOfABinaryType_ownInheritedAndFromItsTraits_withWhatsAtTheOtherEnd() {
        List<Map<String, Object>> perspectives = webTestClient.get().uri("/api/admin/binary-schema/types/video/perspectives")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com")).exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<Map<String, Object>>>() {}).returnResult().getResponseBody();

        assertThat(perspectives).anySatisfy(p -> assertThat(p).containsEntry("name", "keyframes").containsEntry("target", "raster"));
        assertThat(perspectives).anySatisfy(p -> assertThat(p).containsEntry("name", "posterFrame").containsEntry("max", 1));
        assertThat(perspectives).as("from the transcribable trait").anySatisfy(p -> assertThat(p).containsEntry("name", "transcripts"));
        webTestClient.get().uri("/api/admin/binary-schema/types/hologram/perspectives")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com")).exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void aUserWhoIsntAnAdmin_isRefused() {
        String email = "binary-schema-" + UUID.randomUUID() + "@example.com";
        userStore.createUser("Plain User", email, false);

        webTestClient.get().uri("/api/admin/binary-schema/acceptable")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email)).exchange()
                .expectStatus().isForbidden();
    }
}
