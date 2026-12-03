package org.ntrloc.graph.changeset;

import org.ntrloc.graph.db.partition.security.repository.UserAccessCache;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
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

// Changesets' groups and memberships (docs/ntrloc-drafts-plan.md step 2.4): each changeset's changes (tables
// changeset_group_change, changeset_membership_change) and its ChangesetGroups view, built from live's groups as they
// are now. Written only by ChangesetUserService; other changeset code reads through ChangesetGroupStoreReader.
@Component
public class ChangesetGroupStore implements ChangesetGroupStoreReader {

    private static final String GROUPS_CHANGED_TOPIC = "groupsChanged";
    private static final String PARAM_CHANGESET_ID = "changesetId";
    private static final String PARAM_GROUP_ID = "groupId";
    private static final String PARAM_VALUE = "value";
    private static final String PARAM_USER_ID = "userId";

    // A changeset's view, and the live generation it was built at: a later one means a rebuild.
    private record CachedView(long liveGeneration, ChangesetGroups changeset) {}

    private final JdbcClient jdbcClient;
    private final UserGroupStore liveGroups;
    private final UserAccessCache liveUsers;
    private final ChangesetTopics.ChangesetTopic<String> groupsChangedTopic;
    private final Map<UUID, CachedView> views = new ConcurrentHashMap<>();

    public ChangesetGroupStore(JdbcClient jdbcClient, UserGroupStore liveGroups, UserAccessCache liveUsers, ChangesetTopics topics) {
        this.jdbcClient = jdbcClient;
        this.liveGroups = liveGroups;
        this.liveUsers = liveUsers;
        this.groupsChangedTopic = topics.topic(GROUPS_CHANGED_TOPIC, changesetId -> views.remove(UUID.fromString(changesetId)));
    }

    @Override
    public ChangesetGroups view(UUID changesetId) {
        // Read before building: a live change committed during the build leaves the view a generation
        // behind, so the next read builds it again.
        long generation = liveUsers.generation();
        return views.compute(changesetId, (id, cached) -> cached != null && cached.liveGeneration() == generation
                ? cached
                : new CachedView(generation, build(id))).changeset();
    }

    /** As view, built afresh and not kept: for apply, whose live writes a view mustn't be cached with. */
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
                .query((rs, _) -> new ChangesetGroupChange(rs.getObject("group_id", UUID.class), rs.getBoolean("created"), rs.getBoolean("deleted"),
                        rs.getString("name"), rs.getString("base_name"), rs.getObject("parent_id", UUID.class), rs.getObject("base_parent_id", UUID.class),
                        rs.getObject("deleted_touches", Integer.class)))
                .list();
    }

    @Override
    public List<ChangesetMembershipChange> membershipChanges(UUID changesetId) {
        return jdbcClient.sql("SELECT user_id, group_id, member, base_member FROM changeset_membership_change WHERE changeset_id = :changesetId")
                .param(PARAM_CHANGESET_ID, changesetId)
                .query((rs, _) -> new ChangesetMembershipChange(rs.getObject("user_id", UUID.class), rs.getObject("group_id", UUID.class),
                        rs.getBoolean("member"), rs.getBoolean("base_member")))
                .list();
    }

    /** A group the changeset makes; its id, which it keeps when the changeset is applied. */
    public UUID create(UUID changesetId, String name, UUID parentId) {
        UUID id = jdbcClient.sql("""
                INSERT INTO changeset_group_change (changeset_id, group_id, created, name, parent_id)
                VALUES (:changesetId, uuidv7(), TRUE, :name, :parentId) RETURNING group_id
                """)
                .param(PARAM_CHANGESET_ID, changesetId).param("name", name).param("parentId", parentId).query(UUID.class).single();
        changed(changesetId);
        return id;
    }

    /** The group's name in the changeset; `liveName` is live's now, or null for a group the changeset makes. */
    public void setName(UUID changesetId, UUID groupId, String name, String liveName) {
        setField(changesetId, groupId, "name", "base_name", "text", name.equals(liveName) ? null : name, liveName);
    }

    /** The group's parent in the changeset; `liveParentId` is live's now, or null for a group the changeset makes. */
    public void setParent(UUID changesetId, UUID groupId, UUID parentId, UUID liveParentId) {
        setField(changesetId, groupId, "parent_id", "base_parent_id", "uuid", parentId.equals(liveParentId) ? null : parentId, liveParentId);
    }

    // A group the changeset makes takes the value as it is. A live group: the value and live's as its base, or,
    // set back to live's, neither (and a row left with no change goes).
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
     * The changeset removes the group: a live one is marked deleted, with live's changes to it so far (`touches`);
     * one the changeset makes goes, with its memberships.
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

    /** A live group the changeset deleted is back, with whatever else the changeset changed about it. */
    public void restore(UUID changesetId, UUID groupId) {
        jdbcClient.sql("UPDATE changeset_group_change SET deleted = FALSE, deleted_touches = NULL WHERE changeset_id = :changesetId AND group_id = :groupId")
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).update();
        removeIfUnchanged(changesetId, groupId);
        changed(changesetId);
    }

    // --- Reconciling (step 2.5): a change kept now starts from live as it is ---

    public void rebaseName(UUID changesetId, UUID groupId, String liveName) {
        rebase(changesetId, groupId, "base_name = :value", liveName);
    }

    public void rebaseParent(UUID changesetId, UUID groupId, UUID liveParentId) {
        rebase(changesetId, groupId, "base_parent_id = :value", liveParentId);
    }

    public void rebaseDelete(UUID changesetId, UUID groupId, int touches) {
        rebase(changesetId, groupId, "deleted_touches = :value", touches);
    }

    private void rebase(UUID changesetId, UUID groupId, String set, Object value) {
        jdbcClient.sql("UPDATE changeset_group_change SET " + set + " WHERE changeset_id = :changesetId AND group_id = :groupId")
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).param(PARAM_VALUE, value).update();
        changed(changesetId);
    }

    /** The changeset no longer changes the group at all (live deleted it). */
    public void discard(UUID changesetId, UUID groupId) {
        jdbcClient.sql("DELETE FROM changeset_group_change WHERE changeset_id = :changesetId AND group_id = :groupId")
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).update();
        changed(changesetId);
    }

    /** The changeset no longer changes this membership (live deleted the user or group). */
    public void discardMembership(UUID changesetId, UUID userId, UUID groupId) {
        jdbcClient.sql("DELETE FROM changeset_membership_change WHERE changeset_id = :changesetId AND user_id = :userId AND group_id = :groupId")
                .param(PARAM_CHANGESET_ID, changesetId).param(PARAM_USER_ID, userId).param(PARAM_GROUP_ID, groupId).update();
        changed(changesetId);
    }

    /** Whether the user is in the group in the changeset; set to live's value, the changeset no longer changes it. */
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
        changed(changesetId);
    }

    private void removeIfUnchanged(UUID changesetId, UUID groupId) {
        jdbcClient.sql("""
                DELETE FROM changeset_group_change WHERE changeset_id = :changesetId AND group_id = :groupId
                  AND NOT created AND NOT deleted AND name IS NULL AND parent_id IS NULL
                """).param(PARAM_CHANGESET_ID, changesetId).param(PARAM_GROUP_ID, groupId).update();
    }

    boolean hasCachedView(UUID changesetId) {
        return views.containsKey(changesetId);
    }

    /** The changeset has closed: its view goes, on every node, once the caller's transaction commits. */
    public void forget(UUID changesetId) {
        changed(changesetId);
    }

    // Once the caller's transaction ends: drop this node's view of the changeset, then tell the other nodes. Rolled
    // back too, since a view read inside the transaction may hold what it wrote.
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
}
