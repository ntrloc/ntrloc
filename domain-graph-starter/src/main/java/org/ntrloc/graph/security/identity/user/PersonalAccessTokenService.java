/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.user;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;

import org.ntrloc.graph.security.identity.user.UserStore.PersonalAccessTokenRecord;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Issues, lists and revokes personal access tokens, storing only their hashes. */
@Service
public class PersonalAccessTokenService {

    private static final String TOKEN_PREFIX = "";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserStore store;

    /**
     * Creates the service.
     *
     * @param store holds the tokens
     */
    public PersonalAccessTokenService(UserStore store) {
        this.store = store;
    }

    /**
     * The raw token is included here and nowhere else — it's never stored, only its hash is.
     *
     * @param id the token's id
     * @param name what it's called
     * @param rawToken its raw value
     * @param expiresAt when it expires; null for never
     */
    public record IssuedToken(UUID id, String name, String rawToken, OffsetDateTime expiresAt) {}

    /**
     * Issues a token to a user.
     *
     * @param principal the user
     * @param name what the token is called
     * @param expiresInDays how long it lasts; null for no expiry
     * @return the token, with its raw value
     */
    public IssuedToken issue(NtrlocPrincipal principal, String name, Integer expiresInDays) {
        String rawToken = generateToken();
        OffsetDateTime expiresAt = expiresInDays == null ? null : OffsetDateTime.now(ZoneOffset.UTC).plusDays(expiresInDays);
        UUID id = store.createPersonalAccessToken(principal.id(), hash(rawToken), name, expiresAt);
        return new IssuedToken(id, name, rawToken, expiresAt);
    }

    /**
     * A user's tokens.
     *
     * @param principal the user
     * @return the tokens
     */
    public List<PersonalAccessTokenRecord> list(NtrlocPrincipal principal) {
        return store.listTokensForUser(principal.id());
    }

    /**
     * A user's tokens, for an admin.
     *
     * @param userId the user
     * @return the tokens
     */
    public List<PersonalAccessTokenRecord> listForUser(UUID userId) {
        return store.listTokensForUser(userId);
    }

    /**
     * Issues a token to a user, for an admin.
     *
     * @param userId the user
     * @param name what the token is called
     * @param expiresInDays how long it lasts; null for no expiry
     * @return the token, with its raw value
     */
    public IssuedToken issueForUser(UUID userId, String name, Integer expiresInDays) {
        String rawToken = generateToken();
        OffsetDateTime expiresAt = expiresInDays == null ? null : OffsetDateTime.now(ZoneOffset.UTC).plusDays(expiresInDays);
        UUID id = store.createPersonalAccessToken(userId, hash(rawToken), name, expiresAt);
        return new IssuedToken(id, name, rawToken, expiresAt);
    }

    /**
     * Revokes a user's token, for an admin.
     *
     * @param userId the user
     * @param tokenId the token
     */
    public void revokeForUser(UUID userId, UUID tokenId) {
        store.revokeToken(tokenId, userId);
    }

    /**
     * Revokes one of a user's own tokens.
     *
     * @param principal the user
     * @param tokenId the token
     */
    public void revoke(NtrlocPrincipal principal, UUID tokenId) {
        store.revokeToken(tokenId, principal.id());
    }

    private static String generateToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * The hash a token is stored and looked up by.
     *
     * @param rawToken the token's raw value
     * @return its SHA-256 hash, in hex
     */
    public static String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
