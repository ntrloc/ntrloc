/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import org.ntrloc.graph.configuration.changeset.ChangesetTopics;
import org.ntrloc.graph.security.identity.user.UserAccessCache;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Changesets' groups and memberships: each changeset's changes (tables changeset_group_change,
 * changeset_membership_change) and its ChangesetGroups view, built from live's groups as they are now. Written only by
 * ChangesetUserService; other changeset code reads through ChangesetGroupStoreReader.
 */
@Component
public class ChangesetGroupStore implements ChangesetGroupStoreReader {

    private static final String COL_GROUP_ID = "group_id";

    private static final String GROUPS_CHANGED_TOPIC = "groupsChanged";
    private static final String PARAM_CHANGESET_ID = "changesetId";
    private static final String PARAM_GROUP_ID = "groupId";
    private static final String PARAM_VALUE = "value";
    private static final String PARAM_USER_ID = "userId";

    /** A changeset's view, and the live generation it was built at: a later one means a rebuild. */
    private record CachedView(long liveGeneration, ChangesetGroups changeset) {}

    private final JdbcClient jdbcClient;
    private final UserGroupStore liveGroups;
    private final UserAccessCache liveUsers;
    private final ChangesetTopics.ChangesetTopic<String> groupsChangedTopic;
    private final Map<UUID, CachedView> views = new ConcurrentHashMap<>();

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     * @param liveGroups live's groups
     * @param liveUsers live's users, for building views
     * @param topics changeset topics, for telling other nodes
     */
    public ChangesetGroupStore(JdbcClient jdbcClient, UserGroupStore liveGroups, UserAccessCache liveUsers, ChangesetTopics topics) {
        this.jdbcClient = jdbcClient;
        this.liveGroups = liveGroups;
        this.liveUsers = liveUsers;
        this.groupsChangedTopic = topics.topic(GROUPS_CHANGED_TOPIC, changesetId -> views.remove(UUID.fromString(changesetId)));
    }

    @Override
    public ChangesetGroups view(UUID changesetId) {
        // Read before building: a live change committed during the build leaves the view a generation behind, so the
        // next read builds it again.
        long generation = liveUsers.generation();
        return views.compute(changesetId, (id, cached) -> cached != null && cached.liveGeneration() == generation
                ? cached
                : new CachedView(generation, build(id))).changeset();
    }

    /**
     * As view, built afresh and not kept: for apply, whose live writes a view mustn't be cached with.
     *
     * @param changesetId the changeset
     * @return the view
     */
    public ChangesetGroups build(UUID changesetId) {
        return new ChangesetGroups(liveGroups.listUserGroups(), liveGroups.listMemberships(), groupChanges(changesetId), membershipChanges(changesetId));
    }

    @Override
    public List<ChangesetGroupChange> groupChanges(UUID changesetId) {
        return jdbcClient.sql("""
                SELECT group_id, created, deleted, name, base_name, parent_id, base_parent_id, deleted_touches
                FROM changeset_group_change WHERE changeset_id = :changesetId
                """)
                .param(PARAM_CHANGESET_ID, changesetId)
                .query((rs, _) -> new ChangesetGroupChange(rs.getObject(COL_GROUP_ID, UUID.class), rs.getBoolean("created"), rs.getBoolean("deleted"),
                        rs.getString("name"), rs.getString("base_name"), rs.getObject("parent_id", UUID.class), rs.getObject("base_parent_id", UUID.class),
                        rs.getObject("deleted_touches", Integer.class)))
                .list();
    }

    @Override
    public List<ChangesetMembershipChange> membershipChanges(UUID changesetId) {
        return jdbcClient.sql("SELECT user_id, group_id, member, base_member FROM changeset_membership_change WHERE changeset_id = :changesetId")
                .param(PARAM_CHANGESET_ID, changesetId)
                .query((rs, _) -> new ChangesetMembershipChange(rs.getObject("user_id", UUID.class), rs.getObject(COL_GROUP_ID, UUID.class),
                        rs.getBoolean("member"), rs.getBoolean("base_member")))
                .list();
    }

    /**
     * A group the changeset makes, with the id it keeps when the changeset is applied.
     *
     * @param changesetId the changeset
     * @param groupId the group
     * @param name its name
     * @param parentId its parent
     */
    public void create(UUID changesetId, UUID groupId, String name, UUID parentId) {
        jdbcClient.sql("""
                INSERT INTO changeset_group_change (changeset_id, group_id, created, name, parent_id)
                VALUES (:changesetId, :groupId, TRUE, :name, :parentId)
                """)
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).param("name", name).param("parentId", parentId).update();
        changed(changesetId);
    }

    // --- Bases: where each live group the changeset touches was against live (groups reconcile whole) ---

    /**
     * The base position of each live group the changeset touches.
     *
     * @param changesetId the changeset
     * @return the positions, by group
     */
    public Map<UUID, Long> groupBases(UUID changesetId) {
        Map<UUID, Long> bases = new java.util.HashMap<>();
        jdbcClient.sql("SELECT group_id, base_position FROM changeset_group_base WHERE changeset_id = :changesetId")
                .param(PARAM_CHANGESET_ID, changesetId)
                .query((rs, _) -> bases.put(rs.getObject(COL_GROUP_ID, UUID.class), rs.getLong("base_position"))).list();
        return bases;
    }

    /**
     * The group is touched from here on, against live at {@code position}; kept as it was if it already is.
     *
     * @param changesetId the changeset
     * @param groupId the group
     * @param position the live changelog position
     */
    public void touchGroup(UUID changesetId, UUID groupId, long position) {
        jdbcClient.sql("""
                INSERT INTO changeset_group_base (changeset_id, group_id, base_position) VALUES (:changesetId, :groupId, :position)
                ON CONFLICT (changeset_id, group_id) DO NOTHING
                """).param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).param("position", position).update();
    }

    /**
     * The changeset's changes to the group now start from live at {@code position} (reconciled: keep).
     *
     * @param changesetId the changeset
     * @param groupId the group
     * @param position the live changelog position
     */
    public void rebaseGroup(UUID changesetId, UUID groupId, long position) {
        jdbcClient.sql("""
                INSERT INTO changeset_group_base (changeset_id, group_id, base_position) VALUES (:changesetId, :groupId, :position)
                ON CONFLICT (changeset_id, group_id) DO UPDATE SET base_position = EXCLUDED.base_position
                """).param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).param("position", position).update();
        changed(changesetId);
    }

    /**
     * The changeset drops everything it changes about the group: the group's change, its memberships, its base.
     *
     * @param changesetId the changeset
     * @param groupId the group
     */
    public void discardGroup(UUID changesetId, UUID groupId) {
        for (String table : List.of("changeset_group_change", "changeset_membership_change", "changeset_group_base")) {
            jdbcClient.sql("DELETE FROM " + table + " WHERE changeset_id = :changesetId AND group_id = :groupId")
                    .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).update();
        }
        changed(changesetId);
    }

    /** A group the changeset no longer changes at all has no base. */
    private void dropBaseIfUntouched(UUID changesetId, UUID groupId) {
        jdbcClient.sql("""
                DELETE FROM changeset_group_base b WHERE b.changeset_id = :changesetId AND b.group_id = :groupId
                  AND NOT EXISTS (SELECT 1 FROM changeset_group_change c WHERE c.changeset_id = b.changeset_id AND c.group_id = b.group_id)
                  AND NOT EXISTS (SELECT 1 FROM changeset_membership_change m WHERE m.changeset_id = b.changeset_id AND m.group_id = b.group_id)
                """).param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).update();
    }

    /**
     * The group's name in the changeset; {@code liveName} is live's now, or null for a group the changeset makes.
     *
     * @param changesetId the changeset
     * @param groupId the group
     * @param name its name
     * @param liveName live's name now; null for a group the changeset makes
     */
    public void setName(UUID changesetId, UUID groupId, String name, String liveName) {
        setField(changesetId, groupId, "name", "base_name", "text", name.equals(liveName) ? null : name, liveName);
    }

    /**
     * The group's parent in the changeset; {@code liveParentId} is live's now, or null for a group the changeset makes.
     *
     * @param changesetId the changeset
     * @param groupId the group
     * @param parentId its parent
     * @param liveParentId live's parent now; null for a group the changeset makes
     */
    public void setParent(UUID changesetId, UUID groupId, UUID parentId, UUID liveParentId) {
        setField(changesetId, groupId, "parent_id", "base_parent_id", "uuid", parentId.equals(liveParentId) ? null : parentId, liveParentId);
    }

    /**
     * A group the changeset makes takes the value as it is. A live group: the value and live's as its base, or, set
     * back to live's, neither (and a row left with no change goes).
     */
    private void setField(UUID changesetId, UUID groupId, String column, String baseColumn, String type, Object value, Object base) {
        int updated = jdbcClient.sql("UPDATE changeset_group_change SET " + column + " = CAST(:value AS " + type + ") WHERE changeset_id = :changesetId AND group_id = :groupId AND created")
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).param(PARAM_VALUE, value).update();
        if (updated == 0) {
            jdbcClient.sql("INSERT INTO changeset_group_change (changeset_id, group_id, " + column + ", " + baseColumn + ") VALUES (:changesetId, :groupId, CAST(:value AS " + type + "), CAST(:base AS " + type + "))"
                            + " ON CONFLICT (changeset_id, group_id) DO UPDATE SET " + column + " = EXCLUDED." + column + ", " + baseColumn + " = EXCLUDED." + baseColumn)
                    .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId)
                    .param(PARAM_VALUE, value).param("base", value == null ? null : base).update();
            removeIfUnchanged(changesetId, groupId);
        }
        changed(changesetId);
    }

    /**
     * The changeset removes the group: a live one is marked deleted, with live's changes to it so far ({@code touches});
     * one the changeset makes goes, with its memberships.
     *
     * @param changesetId the changeset
     * @param groupId the group
     * @param touches live's changes to it so far
     */
    public void delete(UUID changesetId, UUID groupId, int touches) {
        int removed = jdbcClient.sql("DELETE FROM changeset_group_change WHERE changeset_id = :changesetId AND group_id = :groupId AND created")
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).update();
        if (removed > 0) {
            jdbcClient.sql("DELETE FROM changeset_membership_change WHERE changeset_id = :changesetId AND group_id = :groupId")
                    .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).update();
        } else {
            jdbcClient.sql("""
                    INSERT INTO changeset_group_change (changeset_id, group_id, deleted, deleted_touches) VALUES (:changesetId, :groupId, TRUE, :touches)
                    ON CONFLICT (changeset_id, group_id) DO UPDATE SET deleted = TRUE, deleted_touches = EXCLUDED.deleted_touches
                    """).param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).param("touches", touches).update();
        }
        changed(changesetId);
    }

    /**
     * A live group the changeset deleted is back, with whatever else the changeset changed about it.
     *
     * @param changesetId the changeset
     * @param groupId the group
     */
    public void restore(UUID changesetId, UUID groupId) {
        jdbcClient.sql("UPDATE changeset_group_change SET deleted = FALSE, deleted_touches = NULL WHERE changeset_id = :changesetId AND group_id = :groupId")
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).update();
        removeIfUnchanged(changesetId, groupId);
        changed(changesetId);
    }

    /**
     * The changeset no longer changes the group at all (live deleted it).
     *
     * @param changesetId the changeset
     * @param groupId the group
     */
    public void discard(UUID changesetId, UUID groupId) {
        jdbcClient.sql("DELETE FROM changeset_group_change WHERE changeset_id = :changesetId AND group_id = :groupId")
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).update();
        changed(changesetId);
    }

    /**
     * The changeset no longer changes this membership (live deleted the user or group).
     *
     * @param changesetId the changeset
     * @param userId the user
     * @param groupId the group
     */
    public void discardMembership(UUID changesetId, UUID userId, UUID groupId) {
        jdbcClient.sql("DELETE FROM changeset_membership_change WHERE changeset_id = :changesetId AND user_id = :userId AND group_id = :groupId")
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_USER_ID, userId).param(PARAM_GROUP_ID, groupId).update();
        dropBaseIfUntouched(changesetId, groupId);
        changed(changesetId);
    }

    /**
     * Whether the user is in the group in the changeset; set to live's value, the changeset no longer changes it.
     *
     * @param changesetId the changeset
     * @param userId the user
     * @param groupId the group
     * @param member whether the user is in the group
     * @param liveMember whether the user is in it in live
     */
    public void setMembership(UUID changesetId, UUID userId, UUID groupId, boolean member, boolean liveMember) {
        jdbcClient.sql("DELETE FROM changeset_membership_change WHERE changeset_id = :changesetId AND user_id = :userId AND group_id = :groupId")
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_USER_ID, userId).param(PARAM_GROUP_ID, groupId).update();
        if (member != liveMember) {
            jdbcClient.sql("""
                    INSERT INTO changeset_membership_change (changeset_id, user_id, group_id, member, base_member)
                    VALUES (:changesetId, :userId, :groupId, :member, :baseMember)
                    """).param(PARAM_CHANGESET_ID, changesetId).param(PARAM_USER_ID, userId).param(PARAM_GROUP_ID, groupId)
                    .param("member", member).param("baseMember", liveMember).update();
        }
        dropBaseIfUntouched(changesetId, groupId);
        changed(changesetId);
    }

    private void removeIfUnchanged(UUID changesetId, UUID groupId) {
        jdbcClient.sql("""
                DELETE FROM changeset_group_change WHERE changeset_id = :changesetId AND group_id = :groupId
                  AND NOT created AND NOT deleted AND name IS NULL AND parent_id IS NULL
                """).param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).update();
        dropBaseIfUntouched(changesetId, groupId);
    }

    boolean hasCachedView(UUID changesetId) {
        return views.containsKey(changesetId);
    }

    /**
     * The changeset has closed: its view goes, on every node, once the caller's transaction commits.
     *
     * @param changesetId the changeset
     */
    public void forget(UUID changesetId) {
        changed(changesetId);
    }

    /**
     * Once the caller's transaction ends: drop this node's view of the changeset, then tell the other nodes. Rolled
     * back too, since a view read inside the transaction may hold what it wrote.
     */
    private void changed(UUID changesetId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            publishChanged(changesetId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                publishChanged(changesetId);
            }
        });
    }

    private void publishChanged(UUID changesetId) {
        views.remove(changesetId);
        groupsChangedTopic.publish(changesetId.toString());
    }

    /**
     * Copies a changeset's group changes, membership changes and group bases into another (a clone), with each id
     * found in {@code ids} (a JSON object of old id to new) replaced.
     *
     * @param from the original
     * @param to the clone
     * @param ids new ids by old, as JSON
     */
    public void copy(UUID from, UUID to, String ids) {
        jdbcClient.sql("""
                INSERT INTO changeset_group_change (changeset_id, group_id, created, deleted, name, base_name, parent_id, base_parent_id,
                                                    deleted_touches)
                SELECT :to, COALESCE((CAST(:ids AS jsonb) ->> group_id::text)::uuid, group_id), created, deleted, name, base_name,
                       COALESCE((CAST(:ids AS jsonb) ->> parent_id::text)::uuid, parent_id), base_parent_id, deleted_touches
                FROM changeset_group_change WHERE changeset_id = :from
                """).param("from", from).param("to", to).param("ids", ids).update();
        jdbcClient.sql("""
                INSERT INTO changeset_membership_change (changeset_id, user_id, group_id, member, base_member)
                SELECT :to, user_id, COALESCE((CAST(:ids AS jsonb) ->> group_id::text)::uuid, group_id), member, base_member
                FROM changeset_membership_change WHERE changeset_id = :from
                """).param("from", from).param("to", to).param("ids", ids).update();
        jdbcClient.sql("""
                INSERT INTO changeset_group_base (changeset_id, group_id, base_position)
                SELECT :to, COALESCE((CAST(:ids AS jsonb) ->> group_id::text)::uuid, group_id), base_position
                FROM changeset_group_base WHERE changeset_id = :from
                """).param("from", from).param("to", to).param("ids", ids).update();
        changed(to);
    }
}
