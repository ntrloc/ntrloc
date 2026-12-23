/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

class RequestSigningTest {

    private static final KeyPair KEYS = generate();
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");
    private static final String BODY = "{\"from\":\"product\",\"messages\":[]}";

    @Test
    void aSignatureVerifiesForExactlyWhatWasSigned() {
        String signature = RequestSigning.sign(KEYS.getPrivate(), "product", NOW, BODY);

        assertTrue(RequestSigning.verify(KEYS.getPublic(), "product", NOW, BODY, signature, NOW));
        assertFalse(RequestSigning.verify(KEYS.getPublic(), "product", NOW, BODY + " ", signature, NOW), "body changed");
        assertFalse(RequestSigning.verify(KEYS.getPublic(), "supplier", NOW, BODY, signature, NOW), "claims another relationship");
        assertFalse(RequestSigning.verify(KEYS.getPublic(), "product", NOW.plusMillis(1), BODY, signature, NOW), "timestamp changed");
    }

    @Test
    void aResponseVerifiesOnlyAsTheAnswerToItsRequest_unchanged() {
        byte[] body = "{\"status\":\"ACCEPTED\"}".getBytes();
        String request = RequestSigning.sign(KEYS.getPrivate(), "relationship", NOW, "");
        String signature = RequestSigning.signResponse(KEYS.getPrivate(), request, NOW, 200, body);

        assertTrue(RequestSigning.verifyResponse(KEYS.getPublic(), request, NOW, 200, body, signature, NOW));
        assertFalse(RequestSigning.verifyResponse(KEYS.getPublic(), request, NOW, 200, "{\"status\":\"REVOKED\"}".getBytes(), signature, NOW),
                "body changed");
        assertFalse(RequestSigning.verifyResponse(KEYS.getPublic(), request, NOW, 403, body, signature, NOW), "status changed");
        String another = RequestSigning.sign(KEYS.getPrivate(), "relationship", NOW.plusSeconds(1), "");
        assertFalse(RequestSigning.verifyResponse(KEYS.getPublic(), another, NOW, 200, body, signature, NOW), "replayed for another request");
        assertFalse(RequestSigning.verifyResponse(generate().getPublic(), request, NOW, 200, body, signature, NOW), "another key");
        assertFalse(RequestSigning.verifyResponse(KEYS.getPublic(), request, NOW, 200, body, signature, NOW.plus(Duration.ofMinutes(6))), "stale");
    }

    @Test
    void anotherKeysSignatureDoesNotVerify() {
        String signature = RequestSigning.sign(generate().getPrivate(), "product", NOW, BODY);

        assertFalse(RequestSigning.verify(KEYS.getPublic(), "product", NOW, BODY, signature, NOW));
    }

    @Test
    void aStaleOrFutureRequestIsRefused() {
        String signature = RequestSigning.sign(KEYS.getPrivate(), "product", NOW, BODY);

        assertTrue(RequestSigning.verify(KEYS.getPublic(), "product", NOW, BODY, signature, NOW.plus(Duration.ofMinutes(4))));
        assertFalse(RequestSigning.verify(KEYS.getPublic(), "product", NOW, BODY, signature, NOW.plus(Duration.ofMinutes(6))));
        assertFalse(RequestSigning.verify(KEYS.getPublic(), "product", NOW, BODY, signature, NOW.minus(Duration.ofMinutes(6))));
    }

    @Test
    void garbageIsRefusedNotThrown() {
        assertFalse(RequestSigning.verify(KEYS.getPublic(), "product", NOW, BODY, "not base64!", NOW));
    }

    @Test
    void aFingerprintIsStableAndDistinguishesKeys() {
        String fingerprint = RequestSigning.fingerprint(KEYS.getPublic());

        assertTrue(fingerprint.startsWith("SHA256:"));
        assertEquals(fingerprint, RequestSigning.fingerprint(RequestSigning.decodePublicKey(RequestSigning.encode(KEYS.getPublic()))));
        assertNotEquals(fingerprint, RequestSigning.fingerprint(generate().getPublic()));
    }

    @Test
    void aWeakOrMalformedPublicKeyIsRefused() throws Exception {
        KeyPairGenerator weak = KeyPairGenerator.getInstance("RSA");
        weak.initialize(1024);

        assertThrows(IllegalArgumentException.class, () -> RequestSigning.decodePublicKey(RequestSigning.encode(weak.generateKeyPair().getPublic())));
        assertThrows(IllegalArgumentException.class, () -> RequestSigning.decodePublicKey("not a key"));
    }

    @Test
    void aPrivateKeyRoundTripsThroughItsStoredForm() {
        String signature = RequestSigning.sign(RequestSigning.decodePrivateKey(RequestSigning.encode(KEYS.getPrivate())), "r", NOW, BODY);

        assertTrue(RequestSigning.verify(KEYS.getPublic(), "r", NOW, BODY, signature, NOW));
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
