/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Duration;
import java.time.Instant;

import org.springframework.lang.Nullable;

// Every request this domain makes to a peer: signed over its subject (a relationship id, or REQUEST_SUBJECT), its
// timestamp and its body. The only place this module talks to another domain.
//
// Every answer is checked against the key this domain holds for that peer (RequestSigning.verifyResponse): signed with
// it, as the answer to this very request, unchanged. One that isn't -- unsigned, signed with another key, altered on the
// way, or an old answer replayed -- is refused here, as UnverifiedResponse, and never reaches the caller: it's treated
// as no answer, like a peer that couldn't be reached. The one exception is the answer to a request for a relationship,
// which carries the key it's signed with: postForKey returns it unchecked, for the caller to check against that key.
public class PeeringClient {

    private static final String CONTENT_TYPE = "Content-Type";

    /** An answer whose signature doesn't check out: with its status and body, which say something but can't be trusted far. */
    public static final class UnverifiedResponse extends IOException {
        private final transient Response response;

        public UnverifiedResponse(String message, int status, byte[] body) {
            super(message);
            this.response = new Response(status, new String(body, StandardCharsets.UTF_8));
        }

        public Response response() {
            return response;
        }
    }

    public record Response(int status, String body) {
        public boolean ok() {
            return status / 100 == 2;
        }
    }

    public record Bytes(int status, @Nullable String contentType, byte[] body) {
        public boolean ok() {
            return status / 100 == 2;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Bytes b && status == b.status && java.util.Objects.equals(contentType, b.contentType) && java.util.Arrays.equals(body, b.body);
        }

        @Override
        public int hashCode() {
            return 31 * java.util.Objects.hash(status, contentType) + java.util.Arrays.hashCode(body);
        }

        @Override
        public String toString() {
            return "Bytes[status=" + status + ", contentType=" + contentType + ", " + body.length + " bytes]";
        }
    }

    /** An answer not yet checked: what's needed to check it once the key is known. */
    record Unchecked(Response response, String requestSignature, @Nullable String timestamp, @Nullable String signature) {
        Response verifiedWith(PublicKey key) throws UnverifiedResponse {
            verify(key, requestSignature, response.status(), response.body().getBytes(StandardCharsets.UTF_8), timestamp, signature);
            return response;
        }
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public Response post(String baseUrl, String path, String subject, PrivateKey key, PublicKey peerKey, String body)
            throws IOException, InterruptedException {
        return post(baseUrl, path, subject, key, peerKey, body, Duration.ofSeconds(30));
    }

    public Response post(String baseUrl, String path, String subject, PrivateKey key, PublicKey peerKey, String body, Duration timeout)
            throws IOException, InterruptedException {
        return postForKey(baseUrl, path, subject, key, body, timeout).verifiedWith(peerKey);
    }

    /** As post, for the answer to a request for a relationship: it carries the key to check it with. */
    Unchecked postForKey(String baseUrl, String path, String subject, PrivateKey key, String body)
            throws IOException, InterruptedException {
        return postForKey(baseUrl, path, subject, key, body, Duration.ofSeconds(30));
    }

    /**
     * An unsigned GET, for what a domain says of itself before any relationship (/peering/v1/about). Its answer can't be
     * checked: nothing about it may be relied on.
     */
    Response get(String baseUrl, String path) throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(Duration.ofSeconds(5)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        return new Response(response.statusCode(), response.body());
    }

    private Unchecked postForKey(String baseUrl, String path, String subject, PrivateKey key, String body, Duration timeout)
            throws IOException, InterruptedException {
        Instant now = Instant.now();
        String signature = RequestSigning.sign(key, subject, now, body);
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(timeout)
                .header(CONTENT_TYPE, "application/json")
                .header(RequestSigning.TIMESTAMP_HEADER, Long.toString(now.toEpochMilli()))
                .header(RequestSigning.SIGNATURE_HEADER, signature)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (!RequestSigning.REQUEST_SUBJECT.equals(subject)) {
            request.header(RequestSigning.RELATIONSHIP_HEADER, subject);
        }
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        return new Unchecked(new Response(response.statusCode(), response.body()), signature,
                response.headers().firstValue(RequestSigning.TIMESTAMP_HEADER).orElse(null),
                response.headers().firstValue(RequestSigning.SIGNATURE_HEADER).orElse(null));
    }

    /** The header carrying a pushed binary's description, base64: what's signed in place of its bytes (§9.10). */
    public static final String CONTENT_HEADER = "X-Peering-Content";

    /**
     * Pushes a binary's bytes (materialized-proxies-design §9.10). The signature covers its description, which names the
     * bytes' hash; the target checks the bytes against it before keeping them. Streamed, never held whole.
     */
    public Response postContent(String baseUrl, String path, String subject, PrivateKey key, PublicKey peerKey, String description,
                         java.io.InputStream content) throws IOException, InterruptedException {
        Instant now = Instant.now();
        String signature = RequestSigning.sign(key, subject, now, description);
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofMinutes(30))
                .header(CONTENT_TYPE, "application/octet-stream")
                .header(RequestSigning.RELATIONSHIP_HEADER, subject)
                .header(RequestSigning.TIMESTAMP_HEADER, Long.toString(now.toEpochMilli()))
                .header(RequestSigning.SIGNATURE_HEADER, signature)
                .header(CONTENT_HEADER, java.util.Base64.getEncoder().encodeToString(description.getBytes(StandardCharsets.UTF_8)))
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> content)).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        return new Unchecked(new Response(response.statusCode(), response.body()), signature,
                response.headers().firstValue(RequestSigning.TIMESTAMP_HEADER).orElse(null),
                response.headers().firstValue(RequestSigning.SIGNATURE_HEADER).orElse(null)).verifiedWith(peerKey);
    }

    /** As post, for an answer that isn't text (a binary). Checked whole, before any of it is used. */
    public Bytes postForBytes(String baseUrl, String path, String subject, PrivateKey key, PublicKey peerKey, String body, Duration timeout)
            throws IOException, InterruptedException {
        Instant now = Instant.now();
        String signature = RequestSigning.sign(key, subject, now, body);
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(timeout)
                .header(CONTENT_TYPE, "application/json")
                .header(RequestSigning.RELATIONSHIP_HEADER, subject)
                .header(RequestSigning.TIMESTAMP_HEADER, Long.toString(now.toEpochMilli()))
                .header(RequestSigning.SIGNATURE_HEADER, signature)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        verify(peerKey, signature, response.statusCode(), response.body(),
                response.headers().firstValue(RequestSigning.TIMESTAMP_HEADER).orElse(null),
                response.headers().firstValue(RequestSigning.SIGNATURE_HEADER).orElse(null));
        return new Bytes(response.statusCode(), response.headers().firstValue(CONTENT_TYPE).orElse(null), response.body());
    }

    private static void verify(PublicKey key, String requestSignature, int status, byte[] body, @Nullable String timestamp,
                               @Nullable String signature) throws UnverifiedResponse {
        if (timestamp == null || signature == null) {
            throw new UnverifiedResponse("The peer's answer (HTTP " + status + ") isn't signed", status, body);
        }
        Instant at;
        try {
            at = Instant.ofEpochMilli(Long.parseLong(timestamp));
        } catch (NumberFormatException e) {
            throw new UnverifiedResponse("The peer's answer (HTTP " + status + ") has no usable timestamp", status, body);
        }
        if (!RequestSigning.verifyResponse(key, requestSignature, at, status, body, signature, Instant.now())) {
            throw new UnverifiedResponse("The peer's answer (HTTP " + status + ") isn't signed with its key, or was changed on the way", status, body);
        }
    }

    public static String describe(Exception e) {
        return e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
    }
}
