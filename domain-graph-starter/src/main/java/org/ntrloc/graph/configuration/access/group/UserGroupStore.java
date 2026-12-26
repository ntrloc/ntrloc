/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import org.ntrloc.graph.security.identity.user.UserAccessCache;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Groups and memberships. Groups form a tree under "everyone" (the baseline's security_user_group comment). Writes go
 * through UserService (ArchUnit), whose transaction their changelog entries share.
 */
@Component
public class UserGroupStore {

    private static final String PARAM_USER_ID = "userId";
    private static final String PARAM_GROUP_ID = "groupId";

    /**
     * A group.
     *
     * @param id its id
     * @param name its name
     * @param parentId its parent; null for the root
     */
    public record UserGroupRecord(UUID id, String name, UUID parentId) {}

    /**
     * A membership.
     *
     * @param userId the user
     * @param groupId the group
     */
    public record MembershipRecord(UUID userId, UUID groupId) {}

    private static final String SELECT_GROUPS = "SELECT g.id, g.name, g.parent_id FROM security_user_group g";
    private static final String PARENT_NAME = "parentName";
    private static final String GROUP_KEY_PREFIX = "group:";
    private static final String PARENT_ID = "parentId";

    private static final RowMapper<UserGroupRecord> GROUP_ROW = (rs, _) -> new UserGroupRecord(
            rs.getObject("id", UUID.class), rs.getString("name"), rs.getObject("parent_id", UUID.class));

    private final JdbcClient jdbcClient;
    private final ChangeLog changeLog;
    private final UserAccessCache accessCache;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     * @param changeLog the live changelog
     * @param accessCache cleared when groups change
     */
    public UserGroupStore(JdbcClient jdbcClient, ChangeLog changeLog, UserAccessCache accessCache) {
        this.jdbcClient = jdbcClient;
        this.changeLog = changeLog;
        this.accessCache = accessCache;
    }

    /**
     * A user's effective groups: the groups they're in, and every group above each of those. Everything downstream
     * (grant lookups, UserGrantsView) unions grants over what this returns, so the closure has to be complete here.
     *
     * @param userId the user
     * @return the groups' ids
     */
    public Set<UUID> getUserGroupIdsForUser(UUID userId) {
        return Set.copyOf(jdbcClient.sql("""
                WITH RECURSIVE effective_groups(group_id) AS (
                    SELECT group_id FROM security_user_group_member WHERE user_id = :userId
                    UNION
                    SELECT g.parent_id FROM security_user_group g
                    JOIN effective_groups eg ON g.id = eg.group_id
                    WHERE g.parent_id IS NOT NULL
                )
                SELECT group_id FROM effective_groups
                """)
                .param(PARAM_USER_ID, userId)
                .query((rs, _) -> rs.getObject("group_id", UUID.class))
                .list());
    }

    /**
     * The groups a user is directly in, by name.
     *
     * @param userId the user
     * @return the groups
     */
    public List<UserGroupRecord> getUserGroupsForUser(UUID userId) {
        return jdbcClient.sql(SELECT_GROUPS + " JOIN security_user_group_member gm ON gm.group_id = g.id WHERE gm.user_id = :userId ORDER BY g.name")
                .param(PARAM_USER_ID, userId)
                .query(GROUP_ROW)
                .list();
    }

    /**
     * The root group, "everyone" (DefaultUserGroupInitializer); the database allows only one group without a parent.
     *
     * @param name its name
     * @return the group
     */
    public UserGroupRecord createRootUserGroup(String name) {
        accessCache.changed();
        UUID id = jdbcClient.sql("INSERT INTO security_user_group (name) VALUES (:name) RETURNING id")
                .param("name", name).query(UUID.class).single();
        changeLog.append("group.created", GROUP_KEY_PREFIX + id, List.of(id), null, Map.of("name", name));
        return new UserGroupRecord(id, name, null);
    }

    /**
     * A group directly under the root.
     *
     * @param name its name
     * @return the group
     */
    public UserGroupRecord createUserGroup(String name) {
        accessCache.changed();
        return createUserGroup(name, jdbcClient.sql("SELECT id FROM security_user_group WHERE parent_id IS NULL").query(UUID.class).single());
    }

    /**
     * A group under another.
     *
     * @param name its name
     * @param parentId its parent
     * @return the group
     */
    public UserGroupRecord createUserGroup(String name, UUID parentId) {
        return createUserGroup(null, name, parentId);
    }

    /**
     * With the id given (a group a draft created keeps its draft id), or a new one if null.
     *
     * @param id its id; null for a new one
     * @param name its name
     * @param parentId its parent
     * @return the group
     */
    public UserGroupRecord createUserGroup(UUID id, String name, UUID parentId) {
        accessCache.changed();
        id = jdbcClient.sql("INSERT INTO security_user_group (id, name, parent_id) VALUES (COALESCE(CAST(:id AS uuid), uuidv7()), :name, :parentId) RETURNING id")
                .param("id", id)
                .param("name", name)
                .param(PARENT_ID, java.util.Objects.requireNonNull(parentId, "every group but the root has a parent"))
                .query(UUID.class).single();
        changeLog.append("group.created", GROUP_KEY_PREFIX + id, List.of(id, parentId), null,
                Map.of("name", name, PARENT_ID, parentId, PARENT_NAME, groupName(parentId)));
        return new UserGroupRecord(id, name, parentId);
    }

    /**
     * Group names are unique, checked at each write unless deferred (to the end of the transaction, or until
     * checkNames): applying a draft swaps names or reuses a deleted group's mid-way.
     */
    public void deferNameCheck() {
        jdbcClient.sql("SET CONSTRAINTS security_user_group_name_key DEFERRED").update();
    }

    /** Checks that group names are unique again, once a batch of changes made with the check deferred is done. */
    public void checkNames() {
        jdbcClient.sql("SET CONSTRAINTS security_user_group_name_key IMMEDIATE").update();
    }

    /**
     * Moves the group under newParentId. Refused if that would put the group under itself.
     *
     * @param groupId the group
     * @param newParentId its new parent
     */
    public void setParent(UUID groupId, UUID newParentId) {
        accessCache.changed();
        if (groupId.equals(newParentId) || ancestorsOf(newParentId).contains(groupId)) {
            throw new IllegalArgumentException("A group can't be moved under itself or one of its own subgroups");
        }
        UserGroupRecord group = findUserGroupById(groupId).orElseThrow();
        UUID oldParentId = group.parentId();
        if (newParentId.equals(oldParentId)) return;
        jdbcClient.sql("UPDATE security_user_group SET parent_id = :parentId WHERE id = :id")
                .param(PARENT_ID, newParentId).param("id", groupId).update();
        var changed = new ArrayList<UUID>(List.of(groupId, newParentId));
        if (oldParentId != null) changed.add(oldParentId);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put(PARENT_ID, oldParentId);
        before.put(PARENT_NAME, oldParentId == null ? null : groupName(oldParentId));
        changeLog.append("group.moved", GROUP_KEY_PREFIX + groupId, changed, before,
                Map.of("name", group.name(), PARENT_ID, newParentId, PARENT_NAME, groupName(newParentId)));
    }

    /**
     * Renames a group.
     *
     * @param groupId the group
     * @param name its name
     * @return the group
     */
    public UserGroupRecord updateUserGroup(UUID groupId, String name) {
        accessCache.changed();
        String oldName = groupName(groupId);
        jdbcClient.sql("UPDATE security_user_group SET name = :name WHERE id = :id")
                .param("name", name).param("id", groupId).update();
        if (!name.equals(oldName)) {
            changeLog.append("group.renamed", GROUP_KEY_PREFIX + groupId, List.of(groupId), Map.of("name", oldName), Map.of("name", name));
        }
        return findUserGroupById(groupId).orElseThrow();
    }

    /**
     * Deletes the group and, only with force, every group below it; returns the ids deleted. Without force,
     * a group with subgroups is refused (HasSubgroupsException). The deleted groups' grants, and the
     * changelog entries, are the caller's (UserService).
     *
     * @param groupId the group
     * @param force whether to remove its subgroups too
     * @return the deleted groups' ids
     */
    public List<UUID> deleteUserGroup(UUID groupId, boolean force) {
        accessCache.changed();
        List<UUID> subtree = subtreeOf(groupId);
        if (subtree.size() > 1 && !force) throw new HasSubgroupsException(subtree.size() - 1);
        jdbcClient.sql("DELETE FROM security_user_group WHERE id IN (:ids)").param("ids", subtree).update();
        return subtree;
    }

    /** A group with subgroups can only be deleted with force. */
    public static class HasSubgroupsException extends RuntimeException {
        /**
         * Creates the exception.
         *
         * @param subgroups how many subgroups it has
         */
        public HasSubgroupsException(int subgroups) {
            super("This group has " + subgroups + (subgroups == 1 ? " subgroup" : " subgroups") + "; deleting it needs force=true, which deletes them too");
        }
    }

    /**
     * Adds a user to a group.
     *
     * @param userId the user
     * @param groupId the group
     */
    public void addUserToUserGroup(UUID userId, UUID groupId) {
        accessCache.changed();
        int added = jdbcClient.sql("INSERT INTO security_user_group_member (user_id, group_id) VALUES (:userId, :groupId) ON CONFLICT DO NOTHING")
                .param(PARAM_USER_ID, userId).param(PARAM_GROUP_ID, groupId).update();
        if (added > 0) {
            logMembership("membership.added", userId, groupId);
        }
    }

    /**
     * Removes a user from a group.
     *
     * @param userId the user
     * @param groupId the group
     */
    public void removeUserFromUserGroup(UUID userId, UUID groupId) {
        accessCache.changed();
        int removed = jdbcClient.sql("DELETE FROM security_user_group_member WHERE user_id = :userId AND group_id = :groupId")
                .param(PARAM_USER_ID, userId).param(PARAM_GROUP_ID, groupId).update();
        if (removed > 0) {
            logMembership("membership.removed", userId, groupId);
        }
    }

    private void logMembership(String kind, UUID userId, UUID groupId) {
        Map<String, Object> membership = Map.of(PARAM_USER_ID, userId, "userName", userName(userId), PARAM_GROUP_ID, groupId, "groupName", groupName(groupId));
        changeLog.append(kind, "membership:" + groupId + ":" + userId, List.of(userId, groupId),
                kind.endsWith("removed") ? membership : null, kind.endsWith("added") ? membership : null);
    }

    private String groupName(UUID groupId) {
        return findUserGroupById(groupId).map(UserGroupRecord::name).orElse(null);
    }

    private String userName(UUID userId) {
        return jdbcClient.sql("SELECT display_name FROM security_user WHERE id = :userId")
                .param(PARAM_USER_ID, userId).query(String.class).optional().orElse(null);
    }

    /**
     * Every user not yet in the group joins it (DefaultUserGroupInitializer's backfill into "everyone").
     *
     * @param groupId the group
     */
    public void addAllUsersToUserGroup(UUID groupId) {
        accessCache.changed();
        List<UUID> added = jdbcClient.sql("""
                INSERT INTO security_user_group_member (user_id, group_id)
                SELECT id, :groupId FROM security_user
                WHERE id NOT IN (SELECT user_id FROM security_user_group_member WHERE group_id = :groupId)
                RETURNING user_id
                """)
                .param(PARAM_GROUP_ID, groupId).query(UUID.class).list();
        if (!added.isEmpty()) {
            added.forEach(userId -> logMembership("membership.added", userId, groupId));
        }
    }

    // --- Group reads ---

    /**
     * The group and every group below it, the group first.
     *
     * @param groupId the group
     * @return the groups' ids
     */
    public List<UUID> subtreeOf(UUID groupId) {
        return jdbcClient.sql("""
                WITH RECURSIVE subtree(id, depth) AS (
                    SELECT id, 0 FROM security_user_group WHERE id = :groupId
                    UNION ALL
                    SELECT g.id, s.depth + 1 FROM security_user_group g JOIN subtree s ON g.parent_id = s.id
                )
                SELECT id FROM subtree ORDER BY depth
                """)
                .param(PARAM_GROUP_ID, groupId).query(UUID.class).list();
    }

    /**
     * Every group above this one, nearest first.
     *
     * @param groupId the group
     * @return the groups' ids
     */
    public List<UUID> ancestorsOf(UUID groupId) {
        return jdbcClient.sql("""
                WITH RECURSIVE ancestors(id, depth) AS (
                    SELECT parent_id, 1 FROM security_user_group WHERE id = :groupId AND parent_id IS NOT NULL
                    UNION ALL
                    SELECT g.parent_id, a.depth + 1 FROM security_user_group g JOIN ancestors a ON g.id = a.id WHERE g.parent_id IS NOT NULL
                )
                SELECT id FROM ancestors ORDER BY depth
                """)
                .param(PARAM_GROUP_ID, groupId).query(UUID.class).list();
    }

    /**
     * Direct subgroups.
     *
     * @param groupId the group
     * @return the subgroups
     */
    public List<UserGroupRecord> listMemberUserGroups(UUID groupId) {
        return jdbcClient.sql(SELECT_GROUPS + " WHERE g.parent_id = :groupId ORDER BY g.name")
                .param(PARAM_GROUP_ID, groupId)
                .query(GROUP_ROW)
                .list();
    }

    /**
     * Every membership (a draft's group view is built from them all).
     *
     * @return the memberships
     */
    public List<MembershipRecord> listMemberships() {
        return jdbcClient.sql("SELECT user_id, group_id FROM security_user_group_member")
                .query((rs, _) -> new MembershipRecord(rs.getObject("user_id", UUID.class), rs.getObject("group_id", UUID.class)))
                .list();
    }

    /**
     * Every group.
     *
     * @return the groups
     */
    public List<UserGroupRecord> listUserGroups() {
        return jdbcClient.sql(SELECT_GROUPS + " ORDER BY g.name").query(GROUP_ROW).list();
    }

    /**
     * A group.
     *
     * @param groupId the group
     * @return the group, or empty
     */
    public Optional<UserGroupRecord> findUserGroupById(UUID groupId) {
        return jdbcClient.sql(SELECT_GROUPS + " WHERE g.id = :id")
                .param("id", groupId)
                .query(GROUP_ROW)
                .optional();
    }

    /**
     * A group's direct members.
     *
     * @param groupId the group
     * @return the members
     */
    public List<UserStore.UserRecord> listUserGroupMembers(UUID groupId) {
        return jdbcClient.sql("""
                SELECT u.id, u.display_name, u.email, u.is_admin
                FROM security_user u
                JOIN security_user_group_member gm ON gm.user_id = u.id
                WHERE gm.group_id = :groupId
                ORDER BY u.display_name
                """)
                .param(PARAM_GROUP_ID, groupId)
                .query(UserStore.USER_ROW)
                .list();
    }

    /**
     * A group, by name.
     *
     * @param name its name
     * @return the group, or empty
     */
    public Optional<UserGroupRecord> findUserGroupByName(String name) {
        return jdbcClient.sql(SELECT_GROUPS + " WHERE g.name = :name")
                .param("name", name)
                .query(GROUP_ROW)
                .optional();
    }
}
