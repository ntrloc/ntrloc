/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import org.ntrloc.graph.configuration.access.group.UserGroupStore.MembershipRecord;
import org.ntrloc.graph.configuration.access.group.UserGroupStore.UserGroupRecord;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A changeset's groups and memberships: live's as they are now, with the changeset's changes applied. Immutable;
 * ChangesetGroupStore builds one per changeset and replaces it when either side changes.
 */
public final class ChangesetGroups {

    private final Map<UUID, UserGroupRecord> groups = new HashMap<>();
    private final Map<UUID, Set<UUID>> membersByGroup = new HashMap<>();
    private final Map<UUID, Set<UUID>> groupsByUser = new HashMap<>();
    private final Set<UUID> created = new HashSet<>();
    private final Set<UUID> deleted = new HashSet<>();

    ChangesetGroups(List<UserGroupRecord> liveGroups, List<MembershipRecord> liveMemberships, List<ChangesetGroupChange> changes,
                List<ChangesetMembershipChange> membershipChanges) {
        liveGroups.forEach(g -> groups.put(g.id(), g));
        changes.forEach(this::apply);
        for (var m : memberships(liveMemberships, membershipChanges)) {
            if (!groups.containsKey(m.groupId())) continue;
            membersByGroup.computeIfAbsent(m.groupId(), k -> new HashSet<>()).add(m.userId());
            groupsByUser.computeIfAbsent(m.userId(), k -> new HashSet<>()).add(m.groupId());
        }
    }

    private void apply(ChangesetGroupChange c) {
        if (c.created()) {
            created.add(c.groupId());
            groups.put(c.groupId(), new UserGroupRecord(c.groupId(), c.name(), c.parentId()));
        } else if (c.deleted()) {
            deleted.add(c.groupId());
            groups.remove(c.groupId());
        } else {
            groups.computeIfPresent(c.groupId(), (id, live) -> new UserGroupRecord(id,
                    c.name() != null ? c.name() : live.name(), c.parentId() != null ? c.parentId() : live.parentId()));
        }
    }

    private static Set<MembershipRecord> memberships(List<MembershipRecord> liveMemberships, List<ChangesetMembershipChange> membershipChanges) {
        Set<MembershipRecord> memberships = new HashSet<>(liveMemberships);
        for (var m : membershipChanges) {
            var row = new MembershipRecord(m.userId(), m.groupId());
            if (m.member()) memberships.add(row);
            else memberships.remove(row);
        }
        return memberships;
    }

    /**
     * Every group in the changeset, by name.
     *
     * @return the groups
     */
    public List<UserGroupRecord> groups() {
        return groups.values().stream().sorted(Comparator.comparing(UserGroupRecord::name)).toList();
    }

    /**
     * A group.
     *
     * @param groupId the group
     * @return the group, or empty
     */
    public Optional<UserGroupRecord> find(UUID groupId) {
        return Optional.ofNullable(groups.get(groupId));
    }

    /**
     * A group, by name.
     *
     * @param name its name
     * @return the group, or empty
     */
    public Optional<UserGroupRecord> findByName(String name) {
        return groups.values().stream().filter(g -> g.name().equals(name)).findFirst();
    }

    /**
     * Whether the group is the root.
     *
     * @param groupId the group
     * @return whether it is
     */
    public boolean isRoot(UUID groupId) {
        return find(groupId).map(g -> g.parentId() == null).orElse(false);
    }

    /**
     * The changeset makes this group.
     *
     * @param groupId the group
     * @return whether it does
     */
    public boolean creates(UUID groupId) {
        return created.contains(groupId);
    }

    /**
     * The changeset removes this live group.
     *
     * @param groupId the group
     * @return whether it does
     */
    public boolean deletes(UUID groupId) {
        return deleted.contains(groupId);
    }

    /**
     * The groups the changeset makes.
     *
     * @return their ids
     */
    public Set<UUID> created() {
        return Set.copyOf(created);
    }

    /**
     * A group's direct members.
     *
     * @param groupId the group
     * @return their ids
     */
    public Set<UUID> members(UUID groupId) {
        return Set.copyOf(membersByGroup.getOrDefault(groupId, Set.of()));
    }

    /**
     * Whether a user is directly in a group.
     *
     * @param userId the user
     * @param groupId the group
     * @return whether they are
     */
    public boolean isMember(UUID userId, UUID groupId) {
        return groupsByUser.getOrDefault(userId, Set.of()).contains(groupId);
    }

    /**
     * The user's own groups, by name.
     *
     * @param userId the user
     * @return the groups
     */
    public List<UserGroupRecord> groupsOf(UUID userId) {
        return groupsByUser.getOrDefault(userId, Set.of()).stream().map(groups::get)
                .sorted(Comparator.comparing(UserGroupRecord::name)).toList();
    }

    /**
     * The user's groups and every group above them, as the principal's groups are in live.
     *
     * @param userId the user
     * @return the groups' ids
     */
    public Set<UUID> effectiveGroupIds(UUID userId) {
        Set<UUID> effective = new LinkedHashSet<>();
        for (UUID group : groupsByUser.getOrDefault(userId, Set.of())) {
            effective.add(group);
            effective.addAll(ancestorsOf(group));
        }
        return Set.copyOf(effective);
    }

    /**
     * Every group above this one, nearest first; it stops at a parent the changeset doesn't have.
     *
     * @param groupId the group
     * @return the groups' ids
     */
    public List<UUID> ancestorsOf(UUID groupId) {
        List<UUID> ancestors = new ArrayList<>();
        UserGroupRecord group = groups.get(groupId);
        while (group != null && group.parentId() != null && !ancestors.contains(group.parentId())) {
            ancestors.add(group.parentId());
            group = groups.get(group.parentId());
        }
        return ancestors;
    }

    /**
     * The group and every group below it, by depth, the group first. Each once, even in a cycle live's moves made.
     *
     * @param groupId the group
     * @return the groups' ids
     */
    public List<UUID> subtreeOf(UUID groupId) {
        if (!groups.containsKey(groupId)) return List.of();
        Map<UUID, List<UUID>> children = new HashMap<>();
        groups.values().forEach(g -> {
            if (g.parentId() != null) children.computeIfAbsent(g.parentId(), k -> new ArrayList<>()).add(g.id());
        });
        Set<UUID> subtree = new LinkedHashSet<>(List.of(groupId));
        List<UUID> queue = new ArrayList<>(subtree);
        for (int i = 0; i < queue.size(); i++) {
            for (UUID child : children.getOrDefault(queue.get(i), List.of())) {
                if (subtree.add(child)) queue.add(child);
            }
        }
        return queue;
    }
}
