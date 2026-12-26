/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * What a peer's answer has to be for this domain to act on it: signed with the peer's key, for this very request,
 * unchanged. Anything else -- the kind of thing a machine in the middle could produce -- is refused before it's read.
 */
class PeeringClientTest {

    private static final KeyPair OURS = RequestSigning.generateKeyPair();
    private static final KeyPair PEERS = RequestSigning.generateKeyPair();
    private static final String SUBJECT = "01a289f1-67d2-7c11-b2e0-cf366e1793fb";

    private HttpServer server;
    private String url;
    /** How the peer answers: given the request's signature, the headers and body it sends back. */
    private final AtomicReference<Function<String, Answer>> peer = new AtomicReference<>();
    private final PeeringClient client = new PeeringClient();

    record Answer(int status, String body, String timestamp, String signature) {
    }

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::answer);
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void answer(HttpExchange exchange) throws IOException {
        exchange.getRequestBody().readAllBytes();
        Answer answer = peer.get().apply(exchange.getRequestHeaders().getFirst(RequestSigning.SIGNATURE_HEADER));
        if (answer.timestamp() != null) exchange.getResponseHeaders().add(RequestSigning.TIMESTAMP_HEADER, answer.timestamp());
        if (answer.signature() != null) exchange.getResponseHeaders().add(RequestSigning.SIGNATURE_HEADER, answer.signature());
        byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(answer.status(), body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static Answer signed(KeyPair keys, String requestSignature, int status, String signedBody, String sentBody) {
        Instant now = Instant.now();
        return new Answer(status, sentBody, Long.toString(now.toEpochMilli()),
                RequestSigning.signResponse(keys.getPrivate(), requestSignature, now, status, signedBody.getBytes(StandardCharsets.UTF_8)));
    }

    private PeeringClient.Response post() throws Exception {
        return client.post(url, "/peering/v1/status", SUBJECT, OURS.getPrivate(), PEERS.getPublic(), "", Duration.ofSeconds(5));
    }

    @Test
    void anAnswerSignedByThePeerForThisRequestIsAccepted() throws Exception {
        peer.set(request -> signed(PEERS, request, 200, "{\"status\":\"ACCEPTED\"}", "{\"status\":\"ACCEPTED\"}"));

        assertThat(post().body()).isEqualTo("{\"status\":\"ACCEPTED\"}");
    }

    @Test
    void aRefusalIsSignedToo_andAcceptedAsARefusal() throws Exception {
        peer.set(request -> signed(PEERS, request, 403, "{\"message\":\"revoked\"}", "{\"message\":\"revoked\"}"));

        assertThat(post().status()).isEqualTo(403);
    }

    @Test
    void anUnsignedAnswerIsRefused() {
        peer.set(request -> new Answer(200, "{\"status\":\"ACCEPTED\"}", null, null));

        assertThatThrownBy(this::post).isInstanceOf(PeeringClient.UnverifiedResponse.class).hasMessageContaining("isn't signed");
    }

    @Test
    void anAnswerChangedOnTheWayIsRefused() {
        peer.set(request -> signed(PEERS, request, 200, "{\"status\":\"PENDING\"}", "{\"status\":\"ACCEPTED\"}"));

        assertThatThrownBy(this::post).isInstanceOf(PeeringClient.UnverifiedResponse.class);
    }

    @Test
    void anAnswerSignedWithAnotherKeyIsRefused() {
        KeyPair impostor = RequestSigning.generateKeyPair();
        peer.set(request -> signed(impostor, request, 200, "{\"status\":\"ACCEPTED\"}", "{\"status\":\"ACCEPTED\"}"));

        assertThatThrownBy(this::post).isInstanceOf(PeeringClient.UnverifiedResponse.class);
    }

    @Test
    void theAnswerToAnEarlierRequestIsRefused() throws Exception {
        AtomicReference<Answer> first = new AtomicReference<>();
        peer.set(request -> {
            first.set(signed(PEERS, request, 200, "{\"status\":\"PENDING\"}", "{\"status\":\"PENDING\"}"));
            return first.get();
        });
        post();
        peer.set(request -> first.get()); // replayed, verbatim

        assertThatThrownBy(this::post).isInstanceOf(PeeringClient.UnverifiedResponse.class);
    }

    @Test
    void aBinaryIsCheckedWhole() {
        peer.set(request -> signed(PEERS, request, 200, "PNG...", "PNG..!"));

        assertThatThrownBy(() -> client.postForBytes(url, "/peering/v1/binaries", SUBJECT, OURS.getPrivate(), PEERS.getPublic(), "{}",
                Duration.ofSeconds(5))).isInstanceOf(PeeringClient.UnverifiedResponse.class);
    }

    @Test
    void theAnswerToARequestForARelationshipIsCheckedAgainstTheKeyItCarries() throws Exception {
        peer.set(request -> signed(PEERS, request, 201, "{}", "{}"));

        var unchecked = client.postForKey(url, "/peering/v1/requests", RequestSigning.REQUEST_SUBJECT, OURS.getPrivate(), "{}");

        assertThat(unchecked.verifiedWith(PEERS.getPublic()).status()).isEqualTo(201);
        assertThatThrownBy(() -> unchecked.verifiedWith(RequestSigning.generateKeyPair().getPublic()))
                .isInstanceOf(PeeringClient.UnverifiedResponse.class);
    }
}
