/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import org.ntrloc.graph.configuration.changeset.LiveChange;
import org.ntrloc.graph.configuration.access.group.UserGroupStore.UserGroupRecord;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Which of a changeset's group and membership changes live has put in question: conflicts, where both sides changed the
 * same thing from the same start; and changes no longer valid against live as it is now. Changeset work: it reads live
 * and the changeset, and writes nothing.
 */
@Component
public class ChangesetGroupReconciler {

    private static final String GROUP_KEY_PREFIX = "group:";
    private static final String FIELD_PARENT = "parent";

    /** Why a change needs reconciling. */
    public enum Kind {
        /**
         * Live changed the group (renamed, moved, a member added or removed) since the changeset's change to it was
         * made: keep the changeset's, or take live's.
         */
        CONFLICT,
        /** Live deleted the group the change is about. */
        GROUP_GONE,
        /** Live deleted the user the membership is about. */
        USER_GONE,
        /** Live deleted the parent the changeset puts the group under. */
        PARENT_GONE,
        /** With live's moves, the changeset's would put the group under itself. */
        CYCLE,
        /** Another group has the name the changeset gives. */
        NAME_TAKEN,
        /** Live put new subgroups under a group the changeset deletes. */
        NEW_SUBGROUPS
    }

    /** How a reason is settled. */
    public enum Resolution {
        /** Keep changeset change: it now starts from live as it is. */
        KEEP,
        /** Preserve live change: the changeset drops its change (or, for a delete, brings the group back). */
        USE_LIVE,
        /** Abandon changeset change: for a change that can't stand as it is. */
        ABANDON,
        /** For NEW_SUBGROUPS: the changeset deletes them too. */
        DELETE_SUBGROUPS
    }

    /**
     * A group, or (for a name) just the name.
     *
     * @param id its id
     * @param name its name
     */
    public record Side(UUID id, String name) {}

    /**
     * Why a change needs reconciling. {@code field}: name, parent, created or deleted, or null for the change as a
     * whole. {@code changeset}, {@code live}, {@code base}: the changeset's value, live's now, and live's when the changeset set it, where
     * they apply. {@code groups}: the new subgroups (NEW_SUBGROUPS). {@code liveChanges}: the live changes behind it,
     * shown here instead of as notices.
     *
     * @param kind what kind of reason
     * @param field name, parent, created or deleted; null for the change as a whole
     * @param changeset the changeset's value
     * @param live live's now
     * @param base live's when the changeset set it
     * @param groups the new subgroups, for NEW_SUBGROUPS
     * @param choices the ways to settle it
     * @param liveChanges the live changes behind it
     */
    public record Reason(Kind kind, String field, Side changeset, Side live, Side base, List<Side> groups,
                         List<Resolution> choices, List<LiveChange> liveChanges) {}

    /** A reason, and which notices (by element key) it stands in for. */
    record Found(UUID groupId, UUID userId, Reason reason, Predicate<String> covers) {}

    private static final List<Resolution> KEEP_OR_LIVE = List.of(Resolution.KEEP, Resolution.USE_LIVE);
    private static final List<Resolution> LIVE_ONLY = List.of(Resolution.USE_LIVE);
    private static final List<Resolution> ABANDON_ONLY = List.of(Resolution.ABANDON);

    private final UserGroupStore liveGroups;
    private final UserStore liveUsers;
    private final JdbcClient jdbcClient;

    /**
     * Creates the reconciler.
     *
     * @param liveGroups live's groups
     * @param liveUsers live's users
     * @param jdbcClient runs the SQL
     */
    public ChangesetGroupReconciler(UserGroupStore liveGroups, UserStore liveUsers, JdbcClient jdbcClient) {
        this.liveGroups = liveGroups;
        this.liveUsers = liveUsers;
        this.jdbcClient = jdbcClient;
    }

    /**
     * Everything in the changeset's group and membership changes that needs reconciling. {@code bases}: for each live group it
     * touches, the live changelog's position its changes were made against; {@code since}: the changeset's start, for a group
     * touched before bases were kept.
     */
    List<Found> check(ChangesetGroups changeset, List<ChangesetGroupChange> changes, List<ChangesetMembershipChange> memberships,
                      Map<UUID, Long> bases, long since) {
        Map<UUID, UserGroupRecord> live = liveGroups.listUserGroups().stream().collect(Collectors.toMap(UserGroupRecord::id, Function.identity()));
        Names names = new Names(live, changeset);
        List<Found> found = new ArrayList<>();
        // The live groups the changeset still changes something about: one live has since caught up with entirely
        // (renamed or moved it the same way, made the same member changes) is no longer in question.
        java.util.Set<UUID> touched = checkChanges(changes, changeset, live, names, found);
        java.util.Set<List<UUID>> liveMembers = liveGroups.listMemberships().stream().map(m -> List.of(m.userId(), m.groupId()))
                .collect(Collectors.toSet());
        memberships.stream().filter(m -> !changeset.creates(m.groupId()))
                .filter(m -> m.member() != liveMembers.contains(List.of(m.userId(), m.groupId())))
                .forEach(m -> touched.add(m.groupId()));
        for (UUID g : touched) {
            if (live.containsKey(g) && touches(g, bases.getOrDefault(g, since)) > 0) {
                found.add(new Found(g, null, reason(Kind.CONFLICT, null, null, side(live.get(g)), null, KEEP_OR_LIVE),
                        key -> key.equals(GROUP_KEY_PREFIX + g) || key.startsWith("membership:" + g + ":")));
            }
        }
        checkMemberships(memberships, changeset, live, found);
        return found;
    }

    /** Checks each group change; returns the live groups the changeset still changes. */
    private java.util.Set<UUID> checkChanges(List<ChangesetGroupChange> changes, ChangesetGroups changeset, Map<UUID, UserGroupRecord> live, Names names,
                                             List<Found> found) {
        java.util.Set<UUID> touched = new java.util.LinkedHashSet<>();
        for (var c : changes) {
            if (c.created()) {
                checkCreated(c, changeset, names, found);
                continue;
            }
            if (stillDiffers(c, live.get(c.groupId()))) touched.add(c.groupId());
            if (c.deleted()) checkDeleted(c, changeset, live, found);
            else checkChanged(c, changeset, live.get(c.groupId()), names, found);
        }
        return touched;
    }

    private static boolean stillDiffers(ChangesetGroupChange c, UserGroupRecord live) {
        if (live == null || c.deleted()) return true;
        return (c.name() != null && !c.name().equals(live.name())) || (c.parentId() != null && !c.parentId().equals(live.parentId()));
    }

    private void checkCreated(ChangesetGroupChange c, ChangesetGroups changeset, Names names, List<Found> found) {
        UUID g = c.groupId();
        if (changeset.find(c.parentId()).isEmpty()) {
            found.add(new Found(g, null, reason(Kind.PARENT_GONE, "created", names.of(c.parentId()), null, null, ABANDON_ONLY), group(c.parentId())));
        }
        nameTaken(g, c.name(), changeset).ifPresent(other ->
                found.add(new Found(g, null, reason(Kind.NAME_TAKEN, "created", new Side(null, c.name()), side(other), null, ABANDON_ONLY), group(other.id()))));
    }

    private void checkDeleted(ChangesetGroupChange c, ChangesetGroups changeset, Map<UUID, UserGroupRecord> live, List<Found> found) {
        UUID g = c.groupId();
        if (!live.containsKey(g)) return;
        List<UserGroupRecord> subgroups = changeset.groups().stream().filter(sub -> g.equals(sub.parentId())).toList();
        if (!subgroups.isEmpty()) {
            Set<String> keys = subgroups.stream().map(sub -> GROUP_KEY_PREFIX + sub.id()).collect(Collectors.toSet());
            found.add(new Found(g, null, new Reason(Kind.NEW_SUBGROUPS, "deleted", null, side(live.get(g)), null,
                    subgroups.stream().map(ChangesetGroupReconciler::side).toList(), List.of(Resolution.DELETE_SUBGROUPS, Resolution.USE_LIVE), List.of()), keys::contains));
        }
    }

    private void checkChanged(ChangesetGroupChange c, ChangesetGroups changeset, UserGroupRecord live, Names names, List<Found> found) {
        UUID g = c.groupId();
        if (live == null) {
            found.add(new Found(g, null, reason(Kind.GROUP_GONE, null, null, null, null, LIVE_ONLY), group(g)));
            return;
        }
        if (c.name() != null && !c.name().equals(live.name())) {
            nameTaken(g, c.name(), changeset).ifPresent(other ->
                    found.add(new Found(g, null, reason(Kind.NAME_TAKEN, "name", new Side(null, c.name()), side(other), null, ABANDON_ONLY), group(other.id()))));
        }
        if (c.parentId() != null && !c.parentId().equals(live.parentId())) {
            if (changeset.find(c.parentId()).isEmpty()) {
                found.add(new Found(g, null, reason(Kind.PARENT_GONE, FIELD_PARENT, names.of(c.parentId()), names.of(live.parentId()), null, ABANDON_ONLY),
                        group(c.parentId())));
            } else if (changeset.ancestorsOf(g).contains(g)) {
                Set<String> keys = changeset.ancestorsOf(g).stream().map(id -> GROUP_KEY_PREFIX + id).collect(Collectors.toSet());
                found.add(new Found(g, null, reason(Kind.CYCLE, FIELD_PARENT, names.of(c.parentId()), names.of(live.parentId()), null, ABANDON_ONLY), keys::contains));
            }
        }
    }

    /** Removing a member from a group or user live deleted is already done; adding one can't be. */
    private void checkMemberships(List<ChangesetMembershipChange> memberships, ChangesetGroups changeset, Map<UUID, UserGroupRecord> live, List<Found> found) {
        List<ChangesetMembershipChange> adding = memberships.stream().filter(ChangesetMembershipChange::member).filter(m -> !changeset.deletes(m.groupId())).toList();
        if (adding.isEmpty()) return;
        Set<UUID> users = liveUsers.findUsersByIds(adding.stream().map(ChangesetMembershipChange::userId).collect(Collectors.toSet())).stream()
                .map(UserStore.UserRecord::id).collect(Collectors.toSet());
        for (var m : adding) {
            if (!changeset.creates(m.groupId()) && !live.containsKey(m.groupId())) {
                found.add(new Found(m.groupId(), m.userId(), reason(Kind.GROUP_GONE, null, null, null, null, LIVE_ONLY), group(m.groupId())));
            } else if (!users.contains(m.userId())) {
                found.add(new Found(m.groupId(), m.userId(), reason(Kind.USER_GONE, null, null, null, null, LIVE_ONLY), ("user:" + m.userId())::equals));
            }
        }
    }

    /** How many of live's changes to the group (renamed, moved, its members) there have been since {@code since}. */
    int touches(UUID groupId, long since) {
        return jdbcClient.sql("""
                SELECT COUNT(*) FROM config_change_log
                WHERE seq > :since AND refs @> ARRAY[CAST(:groupId AS uuid)]
                  AND ((kind IN ('group.renamed', 'group.moved') AND element_key = :groupKey)
                    OR (kind IN ('membership.added', 'membership.removed') AND element_key LIKE :membershipKeys))
                """)
                .param("since", since).param("groupId", groupId)
                .param("groupKey", GROUP_KEY_PREFIX + groupId).param("membershipKeys", "membership:" + groupId + ":%")
                .query(Integer.class).single();
    }

    private static java.util.Optional<UserGroupRecord> nameTaken(UUID groupId, String name, ChangesetGroups changeset) {
        return changeset.groups().stream().filter(other -> other.name().equals(name) && !other.id().equals(groupId)).findFirst();
    }

    private static Reason reason(Kind kind, String field, Side changeset, Side live, Side base, List<Resolution> choices) {
        return new Reason(kind, field, changeset, live, base, List.of(), choices, List.of());
    }

    private static Predicate<String> group(UUID groupId) {
        return (GROUP_KEY_PREFIX + groupId)::equals;
    }

    private static Side side(UserGroupRecord g) {
        return new Side(g.id(), g.name());
    }

    /** A group's name wherever it's found: live, the changeset, or live's record of deleting it. */
    private final class Names {
        private final Map<UUID, UserGroupRecord> live;
        private final ChangesetGroups changeset;
        private final Map<UUID, String> deleted = new HashMap<>();

        Names(Map<UUID, UserGroupRecord> live, ChangesetGroups changeset) {
            this.live = live;
            this.changeset = changeset;
        }

        Side of(UUID id) {
            if (id == null) return null;
            String name = changeset.find(id).map(UserGroupRecord::name)
                    .orElseGet(() -> live.containsKey(id) ? live.get(id).name() : deleted.computeIfAbsent(id, ChangesetGroupReconciler.this::deletedName));
            return new Side(id, name);
        }
    }

    private String deletedName(UUID groupId) {
        return jdbcClient.sql("""
                SELECT before ->> 'name' FROM config_change_log WHERE element_key = :key AND kind = 'group.deleted' ORDER BY seq DESC LIMIT 1
                """).param("key", GROUP_KEY_PREFIX + groupId).query(String.class).optional().orElse(null);
    }
}
