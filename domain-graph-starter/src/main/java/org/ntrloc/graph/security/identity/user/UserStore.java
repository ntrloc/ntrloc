/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.user;

import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Users, their local credentials and their personal access tokens. Groups and memberships are UserGroupStore's. Writes
 * go through UserService (ArchUnit), which gives them a transaction for the changelog entries they append.
 */
@Component
public class UserStore {

    private static final String COL_EMAIL = "email";
    private static final String PARAM_USER_ID = "userId";
    private static final String DISPLAY_NAME = "displayName";
    private static final String IS_ADMIN = "isAdmin";

    /**
     * A user.
     *
     * @param id their id
     * @param displayName their display name
     * @param email their email
     * @param isAdmin whether they're an admin
     */
    public record UserRecord(UUID id, String displayName, String email, boolean isAdmin) {}

    /**
     * A user's local credentials.
     *
     * @param userId the user
     * @param passwordHash the password's hash
     * @param active whether they may sign in with it
     */
    public record LocalCredentialsRecord(UUID userId, String passwordHash, boolean active) {}

    /**
     * A personal access token, without its value.
     *
     * @param id the token's id
     * @param userId its owner
     * @param name what it's called
     * @param createdAt when it was issued
     * @param expiresAt when it expires; null for never
     */
    public record PersonalAccessTokenRecord(UUID id, UUID userId, String name, OffsetDateTime createdAt, OffsetDateTime expiresAt) {}

    /** Maps a security_user row. */
    public static final RowMapper<UserRecord> USER_ROW = (rs, _) -> new UserRecord(
            rs.getObject("id", UUID.class),
            rs.getString("display_name"),
            rs.getString(COL_EMAIL),
            rs.getBoolean("is_admin"));

    private final JdbcClient jdbcClient;
    private final ChangeLog changeLog;
    private final UserAccessCache accessCache;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     * @param changeLog records changes to users
     * @param accessCache cleared when users change
     */
    public UserStore(JdbcClient jdbcClient, ChangeLog changeLog, UserAccessCache accessCache) {
        this.jdbcClient = jdbcClient;
        this.changeLog = changeLog;
        this.accessCache = accessCache;
    }

    // --- Principal resolution reads ---

    /**
     * Case-insensitive, matching the unique index on lower(email).
     *
     * @param email the email
     * @return the user, or empty
     */
    public Optional<UserRecord> findUserByEmail(String email) {
        return jdbcClient.sql("SELECT id, display_name, email, is_admin FROM security_user WHERE lower(email) = lower(:email)")
                .param(COL_EMAIL, email)
                .query(USER_ROW)
                .optional();
    }

    /**
     * What every stored user reference (ledger attribution, task assignee, process variable) resolves against -- never
     * the email, which can change over a user's lifetime.
     *
     * @param id the user's id
     * @return the user, or empty
     */
    public Optional<UserRecord> findUserById(UUID id) {
        return jdbcClient.sql("SELECT id, display_name, email, is_admin FROM security_user WHERE id = :userId")
                .param(PARAM_USER_ID, id)
                .query(USER_ROW)
                .optional();
    }

    /**
     * Batched id lookup -- what RegisterStore resolves a page's worth of createdBy/updatedBy UUIDs against in one round
     * trip (UserInfo), rather than one findUserById call per row. Empty input short-circuits rather than issuing "IN
     * ()", which Postgres rejects as a syntax error.
     *
     * @param ids the users' ids
     * @return the users found
     */
    public List<UserRecord> findUsersByIds(Set<UUID> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbcClient.sql("SELECT id, display_name, email, is_admin FROM security_user WHERE id IN (:ids)")
                .param("ids", ids)
                .query(USER_ROW)
                .list();
    }

    /**
     * Used by UserAdminController to populate assignee pickers (e.g. a User Task's assignee select in the process
     * editor) -- not part of principal resolution, just a plain listing.
     *
     * @return every user, by display name
     */
    public List<UserRecord> listUsers() {
        return jdbcClient.sql("SELECT id, display_name, email, is_admin FROM security_user ORDER BY display_name")
                .query(USER_ROW)
                .list();
    }

    // --- Writes. Each appends its changelog entry, in the caller's transaction (UserService). ---

    /**
     * Creates a user.
     *
     * @param displayName their display name
     * @param email their email
     * @param isAdmin whether they're an admin
     * @return the user
     */
    public UserRecord createUser(String displayName, String email, boolean isAdmin) {
        UUID id = jdbcClient.sql("""
                INSERT INTO security_user (display_name, email, is_admin)
                VALUES (:displayName, :email, :isAdmin) RETURNING id
                """)
                .param(DISPLAY_NAME, displayName)
                .param(COL_EMAIL, email).param(IS_ADMIN, isAdmin)
                .query(UUID.class).single();
        changeLog.append("user.created", "user:" + id, List.of(id), null,
                Map.of(DISPLAY_NAME, displayName, COL_EMAIL, email, IS_ADMIN, isAdmin));
        return new UserRecord(id, displayName, email, isAdmin);
    }

    // --- Local credentials ---

    /**
     * Gives a user a local password.
     *
     * @param userId the user
     * @param passwordHash the password's hash
     */
    public void createLocalCredentials(UUID userId, String passwordHash) {
        jdbcClient.sql("""
                INSERT INTO security_local_credentials (user_id, password_hash)
                VALUES (:userId, :passwordHash)
                """)
                .param(PARAM_USER_ID, userId)
                .param("passwordHash", passwordHash)
                .update();
    }

    /**
     * Changes a user's local password.
     *
     * @param userId the user
     * @param newPasswordHash the new password's hash
     */
    public void updatePasswordHash(UUID userId, String newPasswordHash) {
        jdbcClient.sql("UPDATE security_local_credentials SET password_hash = :hash WHERE user_id = :userId")
                .param("hash", newPasswordHash)
                .param(PARAM_USER_ID, userId)
                .update();
    }

    /**
     * Updates a user's details.
     *
     * @param userId the user
     * @param displayName their display name
     * @param email their email
     * @param isAdmin whether they're an admin
     */
    public void updateUser(UUID userId, String displayName, String email, boolean isAdmin) {
        accessCache.changed();
        UserRecord old = findUserById(userId).orElseThrow();
        jdbcClient.sql("UPDATE security_user SET display_name = :displayName, email = :email, is_admin = :isAdmin WHERE id = :userId")
                .param(DISPLAY_NAME, displayName)
                .param(COL_EMAIL, email)
                .param(IS_ADMIN, isAdmin)
                .param(PARAM_USER_ID, userId)
                .update();
        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        if (!old.displayName().equals(displayName)) { before.put(DISPLAY_NAME, old.displayName()); after.put(DISPLAY_NAME, displayName); }
        if (!old.email().equals(email)) { before.put(COL_EMAIL, old.email()); after.put(COL_EMAIL, email); }
        if (old.isAdmin() != isAdmin) { before.put(IS_ADMIN, old.isAdmin()); after.put(IS_ADMIN, isAdmin); }
        if (!after.isEmpty()) {
            after.put(DISPLAY_NAME, displayName);
            changeLog.append("user.updated", "user:" + userId, List.of(userId), before, after);
        }
    }

    /**
     * Cascades to memberships, credentials, tokens and process_group_member. Grant tables refer to principals by a bare
     * UUID, so the user's grants, and the changelog entry, are the caller's (UserService).
     *
     * @param userId the user
     */
    public void deleteUser(UUID userId) {
        accessCache.changed();
        jdbcClient.sql("DELETE FROM security_user WHERE id = :userId")
                .param(PARAM_USER_ID, userId)
                .update();
    }

    /**
     * A user's local credentials.
     *
     * @param userId the user
     * @return the credentials, or empty if they have none
     */
    public Optional<LocalCredentialsRecord> findCredentialsByUserId(UUID userId) {
        return jdbcClient.sql("""
                SELECT user_id, password_hash, active
                FROM security_local_credentials WHERE user_id = :userId
                """)
                .param(PARAM_USER_ID, userId)
                .query((rs, _) -> new LocalCredentialsRecord(
                        rs.getObject("user_id", UUID.class),
                        rs.getString("password_hash"),
                        rs.getBoolean("active")))
                .optional();
    }

    // --- Personal access tokens ---

    /**
     * Stores a new personal access token.
     *
     * @param userId its owner
     * @param tokenHash the token's hash
     * @param name what it's called
     * @param expiresAt when it expires; null for never
     * @return the token's id
     */
    public UUID createPersonalAccessToken(UUID userId, String tokenHash, String name, OffsetDateTime expiresAt) {
        return jdbcClient.sql("""
                INSERT INTO security_personal_access_token (user_id, token_hash, name, expires_at)
                VALUES (:userId, :tokenHash, :name, :expiresAt) RETURNING id
                """)
                .param(PARAM_USER_ID, userId).param("tokenHash", tokenHash)
                .param("name", name).param("expiresAt", expiresAt)
                .query(UUID.class).single();
    }

    /**
     * The owner of an unexpired token.
     *
     * @param tokenHash the token's hash
     * @return the owner, or empty
     */
    public Optional<UserRecord> findUserByValidTokenHash(String tokenHash) {
        return jdbcClient.sql("""
                SELECT u.id, u.display_name, u.email, u.is_admin
                FROM security_user u
                JOIN security_personal_access_token t ON t.user_id = u.id
                WHERE t.token_hash = :tokenHash
                  AND (t.expires_at IS NULL OR t.expires_at > NOW())
                """)
                .param("tokenHash", tokenHash)
                .query(USER_ROW)
                .optional();
    }

    /**
     * A user's tokens.
     *
     * @param userId the user
     * @return the tokens
     */
    public List<PersonalAccessTokenRecord> listTokensForUser(UUID userId) {
        return jdbcClient.sql("""
                SELECT id, user_id, name, created_at, expires_at
                FROM security_personal_access_token WHERE user_id = :userId
                ORDER BY created_at DESC
                """)
                .param(PARAM_USER_ID, userId)
                .query((rs, _) -> new PersonalAccessTokenRecord(
                        rs.getObject("id", UUID.class),
                        rs.getObject("user_id", UUID.class),
                        rs.getString("name"),
                        rs.getObject("created_at", OffsetDateTime.class),
                        rs.getObject("expires_at", OffsetDateTime.class)))
                .list();
    }

    /**
     * Revokes a user's token.
     *
     * @param tokenId the token
     * @param userId its owner
     */
    public void revokeToken(UUID tokenId, UUID userId) {
        jdbcClient.sql("DELETE FROM security_personal_access_token WHERE id = :tokenId AND user_id = :userId")
                .param("tokenId", tokenId).param(PARAM_USER_ID, userId)
                .update();
    }
}
