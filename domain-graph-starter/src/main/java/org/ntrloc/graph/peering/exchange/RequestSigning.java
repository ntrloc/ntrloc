/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/**
 * RSA-SHA256 request signing. Every request names what it's about -- a relationship id, or REQUEST_SUBJECT
 * for a request to establish one -- and is signed over that subject, its timestamp and its body, so it can't be passed
 * off as being about another relationship, altered, or replayed beyond MAX_SKEW. (Replays within MAX_SKEW are made
 * harmless separately, by delivery sequence numbers.)
 *
 * <p>Responses are signed too, by whichever peer answers, with its own key for the relationship (signResponse): the
 * target's key when the source asks (requests, status, changes, deliveries), the source's when the target asks
 * (lookups, searches, binaries). The asker checks every response against the key it holds for that peer and treats a
 * missing or wrong signature as no answer at all.
 */
public final class RequestSigning {

    /** The header naming the relationship a request is for. */
    public static final String RELATIONSHIP_HEADER = "X-Peering-Relationship";
    /** The header carrying when a request or answer was signed. */
    public static final String TIMESTAMP_HEADER = "X-Peering-Timestamp";
    /** The header carrying a request's or answer's signature. */
    public static final String SIGNATURE_HEADER = "X-Peering-Signature";
    /** The subject a request to establish a relationship is signed over, there being no relationship id yet. */
    public static final String REQUEST_SUBJECT = "relationship-request";
    static final Duration MAX_SKEW = Duration.ofMinutes(5);
    private static final int MIN_KEY_BITS = 2048;

    private RequestSigning() {
    }

    /**
     * Signs a subject, timestamp and body.
     *
     * @param key the private key
     * @param subject what the signature is for
     * @param timestamp when it's signed
     * @param body the body
     * @return the signature, base64
     */
    public static String sign(PrivateKey key, String subject, Instant timestamp, String body) {
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(key);
            signature.update(signedContent(subject, timestamp, body));
            return Base64.getEncoder().encodeToString(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Couldn't sign a peering request", e);
        }
    }

    /**
     * True only for a signature over exactly this subject, timestamp and body, made within MAX_SKEW of now.
     *
     * @param key the public key
     * @param subject what the signature is for
     * @param timestamp when it was signed
     * @param body the body
     * @param signatureBase64 the signature
     * @param now the time now
     * @return whether it checks out
     */
    public static boolean verify(PublicKey key, String subject, Instant timestamp, String body, String signatureBase64, Instant now) {
        if (Duration.between(timestamp, now).abs().compareTo(MAX_SKEW) > 0) return false;
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initVerify(key);
            signature.update(signedContent(subject, timestamp, body));
            return signature.verify(Base64.getDecoder().decode(signatureBase64));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    private static byte[] signedContent(String subject, Instant timestamp, String body) {
        return (subject + "\n" + timestamp.toEpochMilli() + "\n" + body).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * A response's signature, by the peer that answers: over the signature of the request it answers (so it can't be
     * passed off as the answer to another request, or replayed as the answer to a later one), its timestamp, its HTTP
     * status and a SHA-256 of its body (so not a byte of it can be changed). Sent in TIMESTAMP_HEADER and
     * SIGNATURE_HEADER, as a request's are.
     *
     * @param key the answering peer's private key
     * @param requestSignature the signature of the request answered
     * @param timestamp when the answer is signed
     * @param status its HTTP status
     * @param body its body
     * @return the signature, base64
     */
    public static String signResponse(PrivateKey key, String requestSignature, Instant timestamp, int status, byte[] body) {
        return sign(key, responseSubject(requestSignature), timestamp, responseBody(status, body));
    }

    /**
     * True only for a response signed with key's private half, as the answer to this request, made within MAX_SKEW.
     *
     * @param key the answering peer's public key
     * @param requestSignature the signature of the request answered
     * @param timestamp when the answer was signed
     * @param status its HTTP status
     * @param body its body
     * @param signatureBase64 the signature
     * @param now the time now
     * @return whether it checks out
     */
    public static boolean verifyResponse(PublicKey key, String requestSignature, Instant timestamp, int status, byte[] body,
                                         String signatureBase64, Instant now) {
        return verify(key, responseSubject(requestSignature), timestamp, responseBody(status, body), signatureBase64, now);
    }

    private static String responseSubject(String requestSignature) {
        return "response:" + requestSignature;
    }

    private static String responseBody(int status, byte[] body) {
        try {
            return status + "\n" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A new key pair for one relationship: keys are per relationship, never per domain. */
    static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(3072);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * What admins compare, by some other means, before a relationship is accepted: SHA-256 over the public key's DER
     * encoding, in the SSH style ("SHA256:" and unpadded base64).
     */
    static String fingerprint(PublicKey key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getEncoded());
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String encode(PublicKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    static String encode(PrivateKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    /**
     * A public key as a peer sent it: X.509 DER, base64, RSA of at least MIN_KEY_BITS.
     *
     * @param base64 the key
     * @return the key
     */
    public static PublicKey decodePublicKey(String base64) {
        try {
            PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
            if (((RSAPublicKey) key).getModulus().bitLength() < MIN_KEY_BITS) {
                throw new IllegalArgumentException("RSA keys must be at least " + MIN_KEY_BITS + " bits");
            }
            return key;
        } catch (GeneralSecurityException | IllegalArgumentException | ClassCastException e) {
            throw new IllegalArgumentException("Not a usable RSA public key: " + e.getMessage(), e);
        }
    }

    /**
     * This domain's private key, as stored: PKCS#8 DER, base64.
     *
     * @param base64 the key
     * @return the key
     */
    public static PrivateKey decodePrivateKey(String base64) {
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Not a PKCS#8 RSA private key", e);
        }
    }
}
