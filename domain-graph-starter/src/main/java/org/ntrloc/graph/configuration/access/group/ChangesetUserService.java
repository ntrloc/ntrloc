/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import org.ntrloc.graph.configuration.changeset.ChangesetChangeLog;
import org.ntrloc.graph.configuration.changeset.ChangesetIdMap;
import org.ntrloc.graph.configuration.changeset.ChangesetScope;
import org.ntrloc.graph.configuration.changeset.ChangesetService;
import org.ntrloc.graph.configuration.changeset.LiveChange;
import org.ntrloc.graph.security.identity.user.UserService;
import org.ntrloc.graph.configuration.access.group.UserGroupStore.UserGroupRecord;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * UserService's counterpart inside a changeset: groups and memberships changed in the changeset, under live's rules
 * applied to the changeset's groups (a unique name, a parent that's there, no cycles, "everyone" stays), each change in
 * the changeset's changelog. The only writer of ChangesetGroupStore. Live is read, never written, until apply, which
 * goes through UserService.
 */
@Service
public class ChangesetUserService {

    private static final String GROUP_KEY_PREFIX = "group:";
    private static final String PARENT_ID = "parentId";
    private static final String PARENT_NAME = "parentName";
    private static final String FIELD_PARENT = "parent";
    private static final String GROUP_NOT_FOUND = "UserGroup not found";

    /**
     * A group change as it stands against live now: fields live has caught up with are left out (null).
     * {@code reconcile}: why live has put it in question; empty if it hasn't.
     *
     * @param groupId the group
     * @param created whether the changeset makes it
     * @param deleted whether the changeset removes it
     * @param name what the changeset names it, if live hasn't caught up
     * @param baseName live's name when the changeset set it
     * @param parentId where it puts it, if live hasn't caught up
     * @param baseParentId live's parent when the changeset set it
     * @param reconcile why live has put it in question
     * @param version its version
     */
    public record GroupChange(UUID groupId, boolean created, boolean deleted, String name, String baseName, UUID parentId, UUID baseParentId,
                              List<ChangesetGroupReconciler.Reason> reconcile, String version) {}

    /**
     * A membership change as it stands against live now.
     *
     * @param userId the user
     * @param groupId the group
     * @param member whether the user is in the group
     * @param reconcile why live has put it in question
     * @param version its version
     */
    public record MembershipChange(UUID userId, UUID groupId, boolean member, List<ChangesetGroupReconciler.Reason> reconcile, String version) {}

    /**
     * A group as the changeset has it after a change, with its new version.
     *
     * @param group the group
     * @param version its new version
     */
    public record SavedGroup(UserGroupRecord group, String version) {}

    /**
     * The changeset's group and membership changes, and the notices of live changes they don't stand in for.
     *
     * @param groups the group changes
     * @param memberships the membership changes
     * @param notices live changes they don't stand in for
     */
    public record GroupChanges(List<GroupChange> groups, List<MembershipChange> memberships, List<LiveChange> notices) {}

    /** What applying one change did. */
    public enum Outcome {
        /** The change was made. */
        APPLIED,

        /** Live already had it, so there was nothing to do. */
        ALREADY_LIVE
    }

    /**
     * What applying one group change did.
     *
     * @param groupId the group
     * @param change renamed, created, moved or deleted
     * @param outcome what applying it did
     */
    public record AppliedGroupChange(UUID groupId, String change, Outcome outcome) {}

    /**
     * What applying one membership change did.
     *
     * @param userId the user
     * @param groupId the group
     * @param member whether the user is in the group
     * @param outcome what applying it did
     */
    public record AppliedMembership(UUID userId, UUID groupId, boolean member, Outcome outcome) {}

    private final ChangesetGroupStore store;
    private final UserGroupStore liveGroups;
    private final UserStore liveUsers;
    private final UserService userService;
    private final ChangesetChangeLog changesetLog;
    private final ChangesetGroupReconciler reconciler;
    private final ChangesetService changesets;
    private final org.ntrloc.graph.configuration.changelog.ChangeLog liveLog;

    /**
     * Creates the service.
     *
     * @param store the changesets' groups
     * @param liveGroups live's groups
     * @param liveUsers live's users
     * @param userService applies changes to live
     * @param changesetLog the changeset's log
     * @param reconciler finds what live has put in question
     * @param changesets the changeset registry
     * @param liveLog the live changelog
     */
    public ChangesetUserService(ChangesetGroupStore store, UserGroupStore liveGroups, UserStore liveUsers, UserService userService,
                                ChangesetChangeLog changesetLog, ChangesetGroupReconciler reconciler,
                                ChangesetService changesets, org.ntrloc.graph.configuration.changelog.ChangeLog liveLog) {
        this.liveLog = liveLog;
        this.changesets = changesets;
        this.reconciler = reconciler;
        this.store = store;
        this.liveGroups = liveGroups;
        this.liveUsers = liveUsers;
        this.userService = userService;
        this.changesetLog = changesetLog;
    }

    /**
     * The changeset's groups and memberships.
     *
     * @param changesetId the changeset
     * @return the groups
     */
    public ChangesetGroups groups(UUID changesetId) {
        return store.view(changesetId);
    }

    /**
     * A group's version in the changeset (an opaque token): what a change to it sends back.
     *
     * @param changesetId the changeset
     * @param groupId the group
     * @return the version
     */
    public String versionOf(UUID changesetId, UUID groupId) {
        return changesets.versionOf(changesetId, key(groupId));
    }

    private static String key(UUID groupId) {
        return GROUP_KEY_PREFIX + groupId;
    }

    // --- Changes in the changeset. A group is one element, its direct members included: each change names the version
    // the group was read at, and is refused (409) if it has moved on since. Each reads the changeset's groups before
    // writing, never after. ---

    /**
     * A new group in the changeset, with an id it keeps when applied.
     *
     * @param scope the changeset
     * @param name its name
     * @param parentId its parent
     * @return the group
     */
    @Transactional
    public SavedGroup createGroup(ChangesetScope scope, String name, UUID parentId) {
        UUID id = UUID.randomUUID();
        String version = changesets.holdForChange(scope, key(id));
        ChangesetGroups groups = open(scope);
        String trimmed = requireName(name);
        if (parentId == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A parent group is required -- 'everyone' is the only top-level group");
        requireGroup(groups, parentId, "Parent group not found");
        requireNameFree(groups, trimmed, null);
        store.create(scope.changesetId(), id, trimmed, parentId);
        changesetLog.append(scope.changesetId(), "group.created", GROUP_KEY_PREFIX + id, List.of(id, parentId), null,
                Map.of("name", trimmed, PARENT_ID, parentId, PARENT_NAME, groups.find(parentId).orElseThrow().name()));
        return new SavedGroup(new UserGroupRecord(id, trimmed, parentId), version);
    }

    /**
     * Saves the group's name and parent, against the version it was read at.
     *
     * @param scope the changeset
     * @param groupId the group
     * @param name its name
     * @param parentId its parent
     * @param version the version it was read at
     * @return the group
     */
    @Transactional
    public SavedGroup saveGroup(ChangesetScope scope, UUID groupId, String name, UUID parentId, String version) {
        String newVersion = settling(scope, groupId, version, () -> {
            move(scope, groupId, parentId);
            rename(scope, groupId, name);
        });
        return new SavedGroup(store.build(scope.changesetId()).find(groupId).orElseThrow(), newVersion);
    }

    private UserGroupRecord rename(ChangesetScope scope, UUID groupId, String name) {
        ChangesetGroups groups = store.build(scope.changesetId());
        UserGroupRecord group = requireGroup(groups, groupId, GROUP_NOT_FOUND);
        String trimmed = requireName(name);
        if (trimmed.equals(group.name())) return group;
        requireNameFree(groups, trimmed, groupId);
        touch(scope, groups, groupId);
        store.setName(scope.changesetId(), groupId, trimmed, groups.creates(groupId) ? null : liveGroup(groupId).name());
        changesetLog.append(scope.changesetId(), "group.renamed", GROUP_KEY_PREFIX + groupId, List.of(groupId), Map.of("name", group.name()), Map.of("name", trimmed));
        return new UserGroupRecord(groupId, trimmed, group.parentId());
    }

    private UserGroupRecord move(ChangesetScope scope, UUID groupId, UUID parentId) {
        ChangesetGroups groups = open(scope);
        UserGroupRecord group = requireGroup(groups, groupId, GROUP_NOT_FOUND);
        if (parentId == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A parent group is required -- 'everyone' is the only top-level group");
        if (group.parentId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "'everyone' has no parent");
        UserGroupRecord parent = requireGroup(groups, parentId, "Parent group not found");
        if (groupId.equals(parentId) || groups.ancestorsOf(parentId).contains(groupId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A group can't be moved under itself or one of its own subgroups");
        }
        if (parentId.equals(group.parentId())) return group;
        touch(scope, groups, groupId);
        store.setParent(scope.changesetId(), groupId, parentId, groups.creates(groupId) ? null : liveGroup(groupId).parentId());
        Map<String, Object> before = new LinkedHashMap<>();
        before.put(PARENT_ID, group.parentId());
        before.put(PARENT_NAME, groups.find(group.parentId()).map(UserGroupRecord::name).orElse(null));
        changesetLog.append(scope.changesetId(), "group.moved", GROUP_KEY_PREFIX + groupId, List.of(groupId, parentId, group.parentId()), before,
                Map.of("name", group.name(), PARENT_ID, parentId, PARENT_NAME, parent.name()));
        return new UserGroupRecord(groupId, group.name(), parentId);
    }

    /**
     * Removes the group in the changeset. As in live: not "everyone", and one with subgroups only with force,
     * which removes them too. A group the changeset made goes entirely, with the changeset's memberships and grants
     * for it; a live one is marked deleted, everything else the changeset changed about it kept for a restore.
     *
     * @param scope the changeset
     * @param groupId the group
     * @param force whether to remove its subgroups too
     * @param version the version it was read at
     * @return the new version
     */
    @Transactional
    public String deleteGroup(ChangesetScope scope, UUID groupId, boolean force, String version) {
        return settling(scope, groupId, version, () -> {
            ChangesetGroups groups = open(scope);
            UserGroupRecord group = requireGroup(groups, groupId, GROUP_NOT_FOUND);
            if (group.parentId() == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot delete the default group");
            int subgroups = groups.subtreeOf(groupId).size() - 1;
            if (subgroups > 0 && !force) throw new ResponseStatusException(HttpStatus.CONFLICT, new UserGroupStore.HasSubgroupsException(subgroups).getMessage());
            deleteSubtree(scope, groups, groupId);
        });
    }

    /** The group and everything below it in the changeset, deepest first. The subgroups' versions move on too. */
    private void deleteSubtree(ChangesetScope scope, ChangesetGroups groups, UUID groupId) {
        List<UUID> subtree = new ArrayList<>(groups.subtreeOf(groupId));
        java.util.Collections.reverse(subtree);
        for (UUID id : subtree) {
            UserGroupRecord deleting = groups.find(id).orElseThrow();
            if (!id.equals(groupId)) changesets.holdForChange(scope, key(id));
            touch(scope, groups, id);
            store.delete(scope.changesetId(), id, 0);
            Map<String, Object> before = new LinkedHashMap<>();
            before.put("name", deleting.name());
            before.put(PARENT_ID, deleting.parentId());
            before.put(PARENT_NAME, groups.find(deleting.parentId()).map(UserGroupRecord::name).orElse(null));
            changesetLog.append(scope.changesetId(), "group.deleted", GROUP_KEY_PREFIX + id, List.of(id, deleting.parentId()), before, null);
        }
    }

    /**
     * Brings back a live group the changeset deleted. Its parent must be there in the changeset, and its name free.
     *
     * @param scope the changeset
     * @param groupId the group
     * @param version the version it was read at
     * @return the group
     */
    @Transactional
    public SavedGroup restoreGroup(ChangesetScope scope, UUID groupId, String version) {
        UserGroupRecord[] restored = new UserGroupRecord[1];
        String newVersion = settling(scope, groupId, version, () -> restored[0] = restore(scope, groupId));
        return new SavedGroup(restored[0], newVersion);
    }

    private UserGroupRecord restore(ChangesetScope scope, UUID groupId) {
        ChangesetGroups groups = open(scope);
        if (!groups.deletes(groupId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The changeset doesn't delete this group");
        var change = store.groupChanges(scope.changesetId()).stream().filter(c -> c.groupId().equals(groupId)).findFirst().orElseThrow();
        var live = liveGroups.findUserGroupById(groupId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Live has deleted this group too"));
        var restored = new UserGroupRecord(groupId, change.name() != null ? change.name() : live.name(), change.parentId() != null ? change.parentId() : live.parentId());
        if (restored.parentId() != null && groups.find(restored.parentId()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Its parent group is deleted in the changeset: restore that first");
        }
        requireNameFree(groups, restored.name(), groupId);
        store.restore(scope.changesetId(), groupId);
        changesetLog.append(scope.changesetId(), "group.restored", GROUP_KEY_PREFIX + groupId, List.of(groupId), null, Map.of("name", restored.name()));
        return restored;
    }

    /**
     * Adds the user to the group, against the group's version. Returns its new version.
     *
     * @param scope the changeset
     * @param userId the user
     * @param groupId the group
     * @param version the group's version it was read at
     * @return the new version
     */
    @Transactional
    public String addMember(ChangesetScope scope, UUID userId, UUID groupId, String version) {
        return settling(scope, groupId, version, () -> writeMembership(scope, userId, groupId, true));
    }

    /**
     * Removes the user from the group, against the group's version.
     *
     * @param scope the changeset
     * @param userId the user
     * @param groupId the group
     * @param version the group's version it was read at
     * @return the new version
     */
    @Transactional
    public String removeMember(ChangesetScope scope, UUID userId, UUID groupId, String version) {
        return settling(scope, groupId, version, () -> writeMembership(scope, userId, groupId, false));
    }

    private void writeMembership(ChangesetScope scope, UUID userId, UUID groupId, boolean member) {
        ChangesetGroups groups = open(scope);
        UserGroupRecord group = requireGroup(groups, groupId, GROUP_NOT_FOUND);
        var user = liveUsers.findUserById(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (groups.isMember(userId, groupId) == member) return;
        touch(scope, groups, groupId);
        boolean liveMember = !groups.creates(groupId) && liveGroups.getUserGroupsForUser(userId).stream().anyMatch(g -> g.id().equals(groupId));
        store.setMembership(scope.changesetId(), userId, groupId, member, liveMember);
        Map<String, Object> membership = Map.of("userId", userId, "userName", user.displayName(), "groupId", groupId, "groupName", group.name());
        changesetLog.append(scope.changesetId(), member ? "membership.added" : "membership.removed", "membership:" + groupId + ":" + userId,
                List.of(userId, groupId), member ? null : membership, member ? membership : null);
    }

    private ChangesetGroups open(ChangesetScope scope) {
        return store.view(scope.changesetId());
    }

    /** A live group the changeset changes is reconciled against live from the first change on (its base). */
    private void touch(ChangesetScope scope, ChangesetGroups groups, UUID groupId) {
        if (!groups.creates(groupId)) store.touchGroup(scope.changesetId(), groupId, liveLog.latestPosition());
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UserGroup name is required");
        return name.trim();
    }

    private static UserGroupRecord requireGroup(ChangesetGroups groups, UUID groupId, String notFound) {
        return groups.find(groupId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, notFound));
    }

    private static void requireNameFree(ChangesetGroups groups, String name, UUID except) {
        groups.findByName(name).filter(g -> !g.id().equals(except)).ifPresent(g -> {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "UserGroup already exists: " + name);
        });
    }

    private UserGroupRecord liveGroup(UUID groupId) {
        return liveGroups.findUserGroupById(groupId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, GROUP_NOT_FOUND));
    }

    // --- What the changeset changes, against live now ---

    /**
     * The changeset's group and membership changes that still differ from live, each with why it needs reconciling; and
     * the notices the reasons don't stand in for.
     *
     * @param scope the changeset
     * @return the changes
     */
    public GroupChanges changes(ChangesetScope scope) {
        UUID changesetId = scope.changesetId();
        ChangesetGroups groups = store.view(changesetId);
        List<LiveChange> notices = changesets.unacknowledgedLiveChanges(scope);
        List<ChangesetGroupReconciler.Found> found = check(groups, changesetId, scope.changeset().changelogPosition());
        Map<List<UUID>, List<ChangesetGroupReconciler.Reason>> reasons = new LinkedHashMap<>();
        for (var f : found) {
            var r = f.reason();
            var shown = new ChangesetGroupReconciler.Reason(r.kind(), r.field(), r.changeset(), r.live(), r.base(), r.groups(), r.choices(),
                    notices.stream().filter(n -> f.covers().test(n.latest().elementKey())).toList());
            reasons.computeIfAbsent(java.util.Arrays.asList(f.groupId(), f.userId()), k -> new ArrayList<>()).add(shown);
        }
        List<LiveChange> uncovered = notices.stream().filter(n -> found.stream().noneMatch(f -> f.covers().test(n.latest().elementKey()))).toList();
        return new GroupChanges(groupChanges(changesetId, reasons), membershipChanges(groups, changesetId, reasons), uncovered);
    }

    private List<GroupChange> groupChanges(UUID changesetId, Map<List<UUID>, List<ChangesetGroupReconciler.Reason>> reasons) {
        List<GroupChange> changes = new ArrayList<>();
        java.util.Set<UUID> listed = new java.util.HashSet<>();
        for (var c : store.groupChanges(changesetId)) {
            listed.add(c.groupId());
            GroupChange change = groupChange(c, reasons.getOrDefault(java.util.Arrays.asList(c.groupId(), null), List.of()), versionOf(changesetId, c.groupId()));
            if (change != null) changes.add(change);
        }
        // A group the changeset changes only the members of, in conflict with live: listed with that reason.
        reasons.forEach((key, groupReasons) -> {
            UUID groupId = key.get(0);
            if (key.get(1) == null && !listed.contains(groupId)) {
                changes.add(new GroupChange(groupId, false, false, null, null, null, null, groupReasons, versionOf(changesetId, groupId)));
            }
        });
        return changes;
    }

    /** What the changeset changes about one group, against live as it is now; null when that's nothing. */
    private GroupChange groupChange(ChangesetGroupChange c, List<ChangesetGroupReconciler.Reason> reconcile, String version) {
        if (c.created()) return new GroupChange(c.groupId(), true, false, c.name(), null, c.parentId(), null, reconcile, version);
        var live = liveGroups.findUserGroupById(c.groupId());
        if (live.isEmpty()) {
            // Live deleted it: a delete is already done; anything else is for reconciling.
            return c.deleted() ? null : new GroupChange(c.groupId(), false, false, c.name(), c.baseName(), c.parentId(), c.baseParentId(), reconcile, version);
        }
        boolean renamed = c.name() != null && !c.name().equals(live.get().name());
        boolean moved = c.parentId() != null && !c.parentId().equals(live.get().parentId());
        if (!c.deleted() && !renamed && !moved && reconcile.isEmpty()) return null;
        return new GroupChange(c.groupId(), false, c.deleted(), renamed ? c.name() : null, renamed ? c.baseName() : null,
                moved ? c.parentId() : null, moved ? c.baseParentId() : null, reconcile, version);
    }

    private List<MembershipChange> membershipChanges(ChangesetGroups groups, UUID changesetId, Map<List<UUID>, List<ChangesetGroupReconciler.Reason>> reasons) {
        return store.membershipChanges(changesetId).stream()
                .filter(m -> !groups.deletes(m.groupId()))
                .filter(m -> groups.creates(m.groupId()) || m.member() != isLiveMember(m.userId(), m.groupId()))
                .map(m -> new MembershipChange(m.userId(), m.groupId(), m.member(),
                        reasons.getOrDefault(java.util.Arrays.asList(m.groupId(), m.userId()), List.of()), versionOf(changesetId, m.groupId())))
                .toList();
    }

    /**
     * How many group and membership changes need reconciling: checked afresh, for apply's transaction.
     *
     * @param changesetId the changeset
     * @param since where the changeset started in the live changelog
     * @return how many
     */
    public int unreconciled(UUID changesetId, long since) {
        return check(store.build(changesetId), changesetId, since).size();
    }

    private List<ChangesetGroupReconciler.Found> check(ChangesetGroups groups, UUID changesetId, long since) {
        return reconciler.check(groups, store.groupChanges(changesetId), store.membershipChanges(changesetId), store.groupBases(changesetId), since);
    }

    // --- Reconciling. Editing the change is the third way. ---

    /**
     * Settles what's in question about a group change ({@code field} null: the group as a whole), against the group's version.
     * Returns its new version.
     *
     * @param scope the changeset
     * @param groupId the group
     * @param field name, parent, created or deleted; null for the change as a whole
     * @param resolution how to settle it
     * @param version the version it was read at
     * @return the new version
     */
    @Transactional
    public String reconcileGroup(ChangesetScope scope, UUID groupId, String field, ChangesetGroupReconciler.Resolution resolution, String version) {
        return settling(scope, groupId, version, () -> {
            ChangesetGroups groups = open(scope);
            long since = scope.changeset().changelogPosition();
            List<ChangesetGroupReconciler.Reason> open = check(groups, scope.changesetId(), since).stream()
                    .filter(f -> f.userId() == null && groupId.equals(f.groupId()) && Objects.equals(field, f.reason().field()))
                    .map(ChangesetGroupReconciler.Found::reason).toList();
            if (open.stream().noneMatch(r -> r.choices().contains(resolution))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, open.isEmpty() ? "Nothing to reconcile there" : "That isn't one of the choices there");
            }
            UUID changesetId = scope.changesetId();
            switch (resolution) {
                case KEEP -> keepChangesetChange(changesetId, groupId);
                case USE_LIVE, ABANDON -> useLive(scope, groups, groupId, field);
                case DELETE_SUBGROUPS -> open.stream().filter(r -> r.kind() == ChangesetGroupReconciler.Kind.NEW_SUBGROUPS)
                        .flatMap(r -> r.groups().stream()).forEach(sub -> deleteSubtree(scope, groups, sub.id()));
            }
            Map<String, Object> after = new LinkedHashMap<>();
            after.put("field", field);
            after.put("resolution", resolution.name());
            changesetLog.append(changesetId, "group.reconciled", GROUP_KEY_PREFIX + groupId, List.of(groupId), null, after);
        });
    }

    /** Keep changeset change: the group's changes now start from live as it is. */
    private void keepChangesetChange(UUID changesetId, UUID groupId) {
        store.rebaseGroup(changesetId, groupId, liveLog.latestPosition());
    }

    /**
     * Preserve live change (or abandon the changeset's): the changeset stops changing the group -- all of it, members
     * included, bringing it back if the changeset deleted it -- or, for a field, that field.
     */
    private void useLive(ChangesetScope scope, ChangesetGroups groups, UUID groupId, String field) {
        UUID changesetId = scope.changesetId();
        if (field == null) {
            if (groups.deletes(groupId)) restoreWithAncestors(scope, groups, groupId);
            store.discardGroup(changesetId, groupId);
        }
        else if (field.equals("name")) store.setName(changesetId, groupId, liveGroup(groupId).name(), liveGroup(groupId).name());
        else if (field.equals(FIELD_PARENT)) store.setParent(changesetId, groupId, liveGroup(groupId).parentId(), liveGroup(groupId).parentId());
        else if (field.equals("created")) deleteSubtree(scope, groups, groupId);
        else restoreWithAncestors(scope, groups, groupId);
    }

    /**
     * Drops a membership change live has orphaned (deleting its user or group): the only way to settle it.
     *
     * @param scope the changeset
     * @param userId the user
     * @param groupId the group
     * @param resolution how to settle it
     * @param version the group's version it was read at
     * @return the new version
     */
    @Transactional
    public String reconcileMembership(ChangesetScope scope, UUID userId, UUID groupId, ChangesetGroupReconciler.Resolution resolution, String version) {
        return settling(scope, groupId, version, () -> {
            ChangesetGroups groups = open(scope);
            boolean open = check(groups, scope.changesetId(), scope.changeset().changelogPosition()).stream()
                    .anyMatch(f -> groupId.equals(f.groupId()) && userId.equals(f.userId()) && f.reason().choices().contains(resolution));
            if (!open) throw new ResponseStatusException(HttpStatus.CONFLICT, "Nothing to reconcile there with that choice");
            store.discardMembership(scope.changesetId(), userId, groupId);
            changesetLog.append(scope.changesetId(), "membership.reconciled", "membership:" + groupId + ":" + userId, List.of(userId, groupId), null,
                    Map.of("resolution", resolution.name()));
        });
    }

    /**
     * Brings back a group the changeset deletes, and the deleted groups above it, so live's new subgroups have a place:
     * top first.
     */
    private void restoreWithAncestors(ChangesetScope scope, ChangesetGroups groups, UUID groupId) {
        Map<UUID, ChangesetGroupChange> changes = new LinkedHashMap<>();
        store.groupChanges(scope.changesetId()).forEach(c -> changes.put(c.groupId(), c));
        List<UserGroupRecord> chain = new ArrayList<>();
        UUID id = groupId;
        while (id != null && groups.deletes(id)) {
            var change = changes.get(id);
            var live = liveGroup(id);
            var restored = new UserGroupRecord(id, change.name() != null ? change.name() : live.name(), change.parentId() != null ? change.parentId() : live.parentId());
            chain.addFirst(restored);
            id = restored.parentId();
        }
        for (var restored : chain) {
            requireNameFree(groups, restored.name(), restored.id());
            store.restore(scope.changesetId(), restored.id());
            changesetLog.append(scope.changesetId(), "group.restored", GROUP_KEY_PREFIX + restored.id(), List.of(restored.id()), null, Map.of("name", restored.name()));
        }
    }

    /**
     * Runs a change to one group, against the version it was read at (refused if it has moved on); live changes it
     * settles are acknowledged with it. Settled: covered by a reason before, by none after. Returns the group's new
     * version.
     */
    private String settling(ChangesetScope scope, UUID groupId, String version, Runnable change) {
        if (version == null || version.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "version is required: the group's, as it was read");
        }
        String result = changesets.holdForChange(scope, key(groupId), version);
        long since = scope.changeset().changelogPosition();
        var before = check(store.view(scope.changesetId()), scope.changesetId(), since);
        change.run();
        if (before.isEmpty()) return result;
        var after = check(store.build(scope.changesetId()), scope.changesetId(), since);
        for (var notice : changesets.unacknowledgedLiveChanges(scope)) {
            String key = notice.latest().elementKey();
            if (before.stream().anyMatch(f -> f.covers().test(key)) && after.stream().noneMatch(f -> f.covers().test(key))) {
                changesets.acknowledgeLiveChanges(scope, key, notice.latest().seq());
            }
        }
        return result;
    }

    private boolean isLiveMember(UUID userId, UUID groupId) {
        return liveGroups.getUserGroupsForUser(userId).stream().anyMatch(g -> g.id().equals(groupId));
    }

    // --- Apply (ChangesetService.apply, in its transaction) ---

    /**
     * Writes the changeset's renames, new groups and moves to live, in an order that keeps live valid at every
     * step: renames, new groups parents first, then moves by their depth in the changeset (each parent already
     * in its final place). Memberships come next, deletions after the grants.
     *
     * @param changesetId the changeset
     * @return what was applied
     */
    public List<AppliedGroupChange> applyGroupChanges(UUID changesetId) {
        // Names are checked once everything is written (applyDeletes), so renames can swap names or take a
        // deleted group's.
        userService.deferGroupNameCheck();
        ChangesetGroups groups = store.build(changesetId);
        List<ChangesetGroupChange> changes = store.groupChanges(changesetId);
        List<AppliedGroupChange> applied = new ArrayList<>();
        Comparator<ChangesetGroupChange> byDepth = Comparator.comparingInt(c -> groups.ancestorsOf(c.groupId()).size());
        for (var c : changes) {
            if (c.created() || c.deleted() || c.name() == null) continue;
            boolean already = liveGroups.findUserGroupById(c.groupId()).map(g -> g.name().equals(c.name())).orElse(false);
            if (!already) userService.renameUserGroup(c.groupId(), c.name());
            applied.add(new AppliedGroupChange(c.groupId(), "renamed", already ? Outcome.ALREADY_LIVE : Outcome.APPLIED));
        }
        changes.stream().filter(ChangesetGroupChange::created).sorted(byDepth).forEach(c -> {
            userService.createUserGroup(c.groupId(), c.name(), c.parentId());
            applied.add(new AppliedGroupChange(c.groupId(), "created", Outcome.APPLIED));
        });
        changes.stream().filter(c -> !c.created() && !c.deleted() && c.parentId() != null).sorted(byDepth).forEach(c -> {
            boolean already = liveGroups.findUserGroupById(c.groupId()).map(g -> Objects.equals(g.parentId(), c.parentId())).orElse(false);
            if (!already) userService.setParent(c.groupId(), c.parentId());
            applied.add(new AppliedGroupChange(c.groupId(), "moved", already ? Outcome.ALREADY_LIVE : Outcome.APPLIED));
        });
        return applied;
    }

    /**
     * Writes the changeset's memberships to live, after its groups (applyGroupChanges); none for a group it deletes.
     *
     * @param changesetId the changeset
     * @return what was applied
     */
    public List<AppliedMembership> applyMemberships(UUID changesetId) {
        ChangesetGroups groups = store.build(changesetId);
        List<AppliedMembership> applied = new ArrayList<>();
        for (var m : store.membershipChanges(changesetId)) {
            if (groups.deletes(m.groupId())) continue;
            boolean already = m.member() == isLiveMember(m.userId(), m.groupId());
            if (!already && m.member()) userService.addMember(m.userId(), m.groupId());
            if (!already && !m.member()) userService.removeMember(m.userId(), m.groupId());
            applied.add(new AppliedMembership(m.userId(), m.groupId(), m.member(), already ? Outcome.ALREADY_LIVE : Outcome.APPLIED));
        }
        return applied;
    }

    /**
     * The groups the changeset deletes, deepest first, after everything else has been applied.
     *
     * @param changesetId the changeset
     * @return what was applied
     */
    public List<AppliedGroupChange> applyDeletes(UUID changesetId) {
        List<AppliedGroupChange> applied = new ArrayList<>();
        store.groupChanges(changesetId).stream().filter(ChangesetGroupChange::deleted)
                .sorted(Comparator.comparingInt((ChangesetGroupChange c) -> liveGroups.ancestorsOf(c.groupId()).size()).reversed())
                .forEach(c -> {
                    boolean already = liveGroups.findUserGroupById(c.groupId()).isEmpty();
                    if (!already) {
                        try {
                            userService.deleteUserGroup(c.groupId(), false);
                        } catch (UserGroupStore.HasSubgroupsException e) {
                            throw new ChangesetService.ChangesetConflictException("A group the changeset deletes has subgroups in live that the changeset doesn't delete");
                        }
                    }
                    applied.add(new AppliedGroupChange(c.groupId(), "deleted", already ? Outcome.ALREADY_LIVE : Outcome.APPLIED));
                });
        userService.checkGroupNames();
        return applied;
    }

    /**
     * The live groups the changeset deletes, as live has them, with their live member counts.
     *
     * @param changesetId the changeset
     * @return the groups, with their member counts
     */
    public List<Map.Entry<UserGroupRecord, Integer>> deletedLiveGroups(UUID changesetId) {
        ChangesetGroups groups = store.view(changesetId);
        return liveGroups.listUserGroups().stream().filter(g -> groups.deletes(g.id()))
                .map(g -> Map.entry(g, liveGroups.listUserGroupMembers(g.id()).size())).toList();
    }

    /**
     * The groups the changeset deletes (apply leaves their grant changes out).
     *
     * @param changesetId the changeset
     * @return the groups' ids
     */
    public java.util.Set<UUID> deletedGroups(UUID changesetId) {
        return store.groupChanges(changesetId).stream().filter(ChangesetGroupChange::deleted).map(ChangesetGroupChange::groupId)
                .collect(java.util.stream.Collectors.toSet());
    }

    /**
     * Called as the changeset closes, in the same transaction.
     *
     * @param changesetId the changeset
     */
    public void changesetClosed(UUID changesetId) {
        store.forget(changesetId);
    }

    // --- Cloning ---

    /**
     * The groups the changeset creates.
     *
     * @param changesetId the changeset
     * @return the groups' ids
     */
    public java.util.Set<UUID> createdGroupIds(UUID changesetId) {
        java.util.Set<UUID> ids = new java.util.HashSet<>();
        store.groupChanges(changesetId).stream().filter(ChangesetGroupChange::created).forEach(g -> ids.add(g.groupId()));
        return ids;
    }

    /**
     * Copies the changeset's group and membership changes, and its group bases, into its clone.
     *
     * @param original the original
     * @param clone the clone
     * @param ids new ids by old, as JSON
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void copyInto(UUID original, UUID clone, ChangesetIdMap ids) {
        store.copy(original, clone, ids.json());
    }
}
