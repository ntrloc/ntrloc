/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.ntrloc.graph.inventory.binary.TestBinaries.SEEDED;

/**
 * The binary register's own facts: provenance, set once by whoever first stores the content, and known properties,
 * written when extraction records what it observed. Real users from AuthorizationTestDataInitializer.
 */
class BinaryRegisterIntegrationTest extends AbstractIntegrationTest {

    /** A PNG's signature and header chunk: enough for content detection to say image/png (a raster image). */
    private static final byte[] PNG_HEADER = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n',
            0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0};

    @Autowired private BinaryWriteService binaryWrite;
    @Autowired private BinaryReadService binaryRead;
    @Autowired private UserStore userStore;
    @Autowired private WebTestClient webTestClient;

    private static byte[] unique(String text) {
        return (text + " " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);
    }

    private UUID idOf(String email) {
        return userStore.findUserByEmail(email).orElseThrow().id();
    }

    private BinaryProvenance provenanceOf(UUID binaryId) {
        return binaryRead.binary(binaryId).orElseThrow().provenance();
    }

    /** Each test's own image, so recorded observations don't meet another test's. */
    private UUID storeImage() throws Exception {
        byte[] png = PNG_HEADER.clone();
        byte[] image = new byte[png.length + 16];
        System.arraycopy(png, 0, image, 0, png.length);
        System.arraycopy(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8), 0, image, png.length, 16);
        return binaryWrite.store(SEEDED, new ByteArrayInputStream(image));
    }

    @Test
    void anUpload_isProvenancedAsTheUploadersOwn() {
        String id = webTestClient.post().uri("/api/binary/upload")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("alice@example.com"))
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(BodyInserters.fromMultipartData(multipart(unique("alice's upload"))))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id").toString();

        assertThat(provenanceOf(UUID.fromString(id))).isEqualTo(new BinaryProvenance.UploadedBy(idOf("alice@example.com")));
    }

    @Test
    void anUploadOnSomeonesBehalf_isProvenancedAsTheirs() {
        UUID alice = idOf("alice@example.com");
        String id = webTestClient.post().uri("/api/binary/upload")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .header("On-Behalf-Of", alice.toString())
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(BodyInserters.fromMultipartData(multipart(unique("uploaded for alice"))))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id").toString();

        assertThat(provenanceOf(UUID.fromString(id))).isEqualTo(new BinaryProvenance.UploadedBy(alice));
    }

    private static org.springframework.util.MultiValueMap<String, org.springframework.http.HttpEntity<?>> multipart(byte[] content) {
        MultipartBodyBuilder body = new MultipartBodyBuilder();
        body.part("file", new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return "upload.txt";
            }
        });
        return body.build();
    }

    @Test
    void storingTheSameContentAgain_keepsWhoeverStoredItFirst() throws Exception {
        byte[] content = unique("first stored by alice");
        UUID first = binaryWrite.store(BinaryProvenance.uploadedBy(idOf("alice@example.com")), new ByteArrayInputStream(content));

        UUID again = binaryWrite.store(SEEDED, new ByteArrayInputStream(content));

        assertThat(again).isEqualTo(first);
        assertThat(provenanceOf(first)).isEqualTo(new BinaryProvenance.UploadedBy(idOf("alice@example.com")));
    }

    @Test
    void whatTheSystemMadeIt_with_isKept() throws Exception {
        UUID source = binaryWrite.store(SEEDED, new ByteArrayInputStream(unique("a source")));
        var made = new BinaryProvenance.MadeBySystem("ffmpeg", "7.1", "playback", Map.of("crf", 23), source);

        UUID rendition = binaryWrite.store(made, new ByteArrayInputStream(unique("a rendition")));

        assertThat(provenanceOf(rendition)).isEqualTo(made);
    }

    @Test
    void knownProperties_areWhatExtractionLastRecorded() throws Exception {
        UUID image = storeImage();
        assertThat(binaryRead.knownProperties(image)).isEmpty();

        binaryWrite.writeProperties(image, Map.of("width", 640, "height", 480, "colorSpace", "sRGB"), Map.of(), Map.of());
        assertThat(binaryRead.knownProperties(image)).containsOnly(
                Map.entry("width", 640), Map.entry("height", 480), Map.entry("colorSpace", "sRGB"));

        binaryWrite.writeProperties(image, Map.of("width", 320), Map.of(), Map.of());
        assertThat(binaryRead.knownProperties(image)).containsOnly(Map.entry("width", 320));
    }

    @Test
    void aKnownProperty_mustBeOneTheBinarysTypeHas_withAValueOfItsType() throws Exception {
        UUID image = storeImage();

        assertThatThrownBy(() -> binaryWrite.writeProperties(image, Map.of("durationMs", 1000), Map.of(), Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("has no known property 'durationMs'");
        assertThatThrownBy(() -> binaryWrite.writeProperties(image, Map.of("width", "wide"), Map.of(), Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'width' is INTEGER, not String");
    }
}
