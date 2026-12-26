/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.ntrloc.graph.configuration.changeset.ChangesetChangeLog;
import org.ntrloc.graph.configuration.changeset.ChangesetIdMap;
import org.ntrloc.graph.configuration.changeset.ChangesetScope;
import org.ntrloc.graph.configuration.changeset.ChangesetService;
import org.ntrloc.graph.configuration.changeset.OverrideReason;
import org.ntrloc.graph.configuration.changeset.OverrideResolution;
import org.ntrloc.graph.configuration.access.category.ChangesetCategories;
import org.ntrloc.graph.configuration.access.category.ChangesetCategoryStoreReader;
import org.ntrloc.graph.configuration.access.group.ChangesetGroupStoreReader;
import org.ntrloc.graph.configuration.access.role.ChangesetRoleStoreReader.AssignmentOverride;
import org.ntrloc.graph.configuration.access.role.ChangesetRoleStoreReader.RoleOverride;
import org.ntrloc.graph.configuration.changeset.ChangesetService.ChangesetNotFoundException;
import org.ntrloc.graph.configuration.access.role.RoleValidator.InvalidRoleException;
import org.ntrloc.graph.configuration.access.role.RoleValidator.Problem;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Roles and assignments in a changeset: live's rules applied to the changeset's roles, each change held as an override
 * with its live base, logged in the changeset's log; what the changeset changes, and what needs reconciling with live;
 * and applying it, through RoleService. The only writer of ChangesetRoleStore.
 */
@Service
public class ChangesetRoleService {

    private static final String DELETED = "DELETED";
    private static final String UPDATED = "UPDATED";
    private static final String CREATED = "CREATED";
    private static final String APPLIED = "APPLIED";
    private static final String DROPPED = "DROPPED";
    private static final String ALREADY_LIVE = "ALREADY_LIVE";

    private static final String ROLE_KEY_PREFIX = "role:";
    private static final Set<String> ROLE_EDITS = Set.of("role.updated", "role.deleted");

    /** How a role or assignment the changeset touches stands against live. */
    public enum ReasonKind {
        /** Live changed the role since the changeset's change was made: keep the changeset's, or take live's. */
        CONFLICT,
        /** Live deleted the role the changeset changes or assigns. */
        ROLE_GONE,
        /** The role, as the changeset has it, doesn't fit the schema or categories as they are now. */
        INVALID,
        /** Another role of the type has the name the changeset gives. */
        NAME_TAKEN,
        /** The user or group an assignment names is gone. */
        PRINCIPAL_GONE
    }

    /**
     * A role the changeset touches: CREATED, UPDATED or DELETED, with anything to settle.
     *
     * @param roleId the role
     * @param itemTypeId the item type
     * @param name its name
     * @param change CREATED, UPDATED or DELETED
     * @param reconcile what to settle
     * @param version its version
     */
    public record RoleChange(UUID roleId, UUID itemTypeId, String name, String change, List<OverrideReason> reconcile, String version) {}

    /**
     * An assignment the changeset makes (assigned) or takes away, with anything to settle.
     *
     * @param roleId the role
     * @param roleName the role's name
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @param assigned whether the changeset assigns it
     * @param reconcile what to settle
     * @param version the role's version
     */
    public record AssignmentChange(UUID roleId, String roleName, String principalType, UUID principalId, boolean assigned, List<OverrideReason> reconcile,
                                   String version) {}

    /**
     * What the changeset changes in roles and assignments.
     *
     * @param roles the role changes
     * @param assignments the assignment changes
     */
    public record RoleChanges(List<RoleChange> roles, List<AssignmentChange> assignments) {}

    /**
     * One applied change: APPLIED, ALREADY_LIVE, or DROPPED (what it named was gone).
     *
     * @param roleId the role
     * @param name its name
     * @param change CREATED, UPDATED or DELETED
     * @param outcome APPLIED, ALREADY_LIVE, or DROPPED when what it named was gone
     */
    public record Applied(UUID roleId, String name, String change, String outcome) {}

    private final ChangesetRoleStoreWriter store;
    private final RoleStoreReader liveRoles;
    private final RoleService roleService;
    private final RoleValidator validator;
    private final ChangeLog changeLog;
    private final ChangesetChangeLog changesetLog;
    private final ChangesetService changesets;
    private final ChangesetGroupStoreReader groups;
    private final UserStore users;
    private final org.ntrloc.graph.configuration.access.category.CategoryStoreReader liveCategories;
    private final ChangesetCategoryStoreReader categoryOverrides;

    /**
     * Creates the service.
     *
     * @param store stores the changeset's overrides
     * @param liveRoles live's roles
     * @param roleService applies roles to live
     * @param validator checks roles against the schema
     * @param changeLog the live changelog
     * @param changesetLog the changeset's log
     * @param changesets the changeset registry
     * @param groups the changeset's groups
     * @param users checks users
     * @param liveCategories live's categories
     * @param categoryOverrides the changeset's category overrides
     */
    public ChangesetRoleService(ChangesetRoleStoreWriter store, RoleStoreReader liveRoles, RoleService roleService, RoleValidator validator,
                                ChangeLog changeLog, ChangesetChangeLog changesetLog, ChangesetService changesets,
                                ChangesetGroupStoreReader groups, UserStore users,
                                org.ntrloc.graph.configuration.access.category.CategoryStoreReader liveCategories,
                                ChangesetCategoryStoreReader categoryOverrides) {
        this.liveCategories = liveCategories;
        this.categoryOverrides = categoryOverrides;
        this.store = store;
        this.liveRoles = liveRoles;
        this.roleService = roleService;
        this.validator = validator;
        this.changeLog = changeLog;
        this.changesetLog = changesetLog;
        this.changesets = changesets;
        this.groups = groups;
        this.users = users;
    }

    // --- Reading ---

    /**
     * The changeset's roles and assignments: live's now, with its overrides applied.
     *
     * @param changesetId the changeset
     * @return the roles
     */
    public ChangesetRoles roles(UUID changesetId) {
        List<RoleOverride> overrides = store.roleOverrides(changesetId);
        Map<UUID, Role> roles = new LinkedHashMap<>();
        liveRoles.getAllRoles().forEach(r -> roles.put(r.id(), r));
        Map<UUID, String> changed = new HashMap<>();
        for (RoleOverride o : overrides) {
            if (o.deleted()) {
                if (roles.remove(o.roleId()) != null) changed.put(o.roleId(), DELETED);
            } else {
                changed.put(o.roleId(), o.created() ? CREATED : UPDATED);
                roles.put(o.roleId(), o.role());
            }
        }
        Set<Role.Assignment> assignments = new java.util.LinkedHashSet<>(liveRoles.getAllAssignments());
        Set<UUID> assignmentChanged = new HashSet<>();
        for (AssignmentOverride a : store.assignmentOverrides(changesetId)) {
            var assignment = new Role.Assignment(a.roleId(), a.principalType(), a.principalId());
            if (a.assigned()) assignments.add(assignment);
            else assignments.remove(assignment);
            assignmentChanged.add(a.roleId());
        }
        assignments.removeIf(a -> !roles.containsKey(a.roleId()));
        return new ChangesetRoles(List.copyOf(roles.values()), List.copyOf(assignments), changed, assignmentChanged);
    }

    // --- Changing ---
    //
    // A role is one element, its assignments included: who holds it and what it grants are saved together, against the
    // role's version, so an edit to one can't pass unnoticed beside an edit to the other.

    /**
     * A role as the changeset has it, with who holds it and its version (an opaque token).
     *
     * @param role the role
     * @param assignments who holds it
     * @param version its version
     */
    public record VersionedRole(Role role, List<Role.Assignment> assignments, String version) {}

    /**
     * A role and who holds it, as the changeset has them, with its version. Empty when it has no such role.
     *
     * @param changesetId the changeset
     * @param roleId the role
     * @return the role, or empty
     */
    public Optional<VersionedRole> role(UUID changesetId, UUID roleId) {
        ChangesetRoles roles = roles(changesetId);
        return roles.find(roleId).map(r -> new VersionedRole(r, roles.assignmentsOf(roleId), changesets.versionOf(changesetId, key(roleId))));
    }

    /**
     * A new role in the changeset, with who holds it, and an id it keeps when applied. Throws InvalidRoleException.
     *
     * @param scope the changeset
     * @param role the role
     * @param assignments who holds it
     * @return the role
     */
    @Transactional
    public VersionedRole create(ChangesetScope scope, Role role, List<Role.Assignment> assignments) {
        Role created = role.withId(UUID.randomUUID());
        requireValid(scope.changesetId(), created);
        assignments.forEach(a -> requirePrincipal(scope.changesetId(), a));
        String version = changesets.holdForChange(scope, key(created.id()));
        store.putRole(scope.changesetId(), new RoleOverride(created.id(), created.itemTypeId(), true, false, created, changeLog.latestPosition()));
        changesetLog.append(scope.changesetId(), "role.created", key(created.id()), List.of(created.id(), created.itemTypeId()), null,
                Map.of("name", created.name()));
        List<Role.Assignment> held = assignments.stream().map(a -> new Role.Assignment(created.id(), a.principalType(), a.principalId())).distinct().toList();
        held.forEach(a -> writeAssignment(scope.changesetId(), a, true));
        return new VersionedRole(created, held, version);
    }

    /**
     * Saves a role whole -- its definition and who holds it -- against the version it was read at. Its item type and
     * kind can't change. Empty when the changeset has no such role; refused (ElementChangedException) when the role has
     * changed in the changeset since that version.
     *
     * @param scope the changeset
     * @param role the role
     * @param assignments who holds it
     * @param version the version it was read at
     * @return the role, or empty
     */
    @Transactional
    public Optional<VersionedRole> save(ChangesetScope scope, Role role, List<Role.Assignment> assignments, String version) {
        ChangesetRoles roles = roles(scope.changesetId());
        Optional<Role> before = roles.find(role.id());
        if (before.isEmpty()) return Optional.empty();
        if (!before.get().itemTypeId().equals(role.itemTypeId()) || before.get().kind() != role.kind()) {
            throw new IllegalArgumentException("a role's item type and kind can't change");
        }
        requireValid(scope.changesetId(), role);
        Set<Role.Assignment> wanted = new java.util.LinkedHashSet<>();
        for (Role.Assignment a : assignments) {
            var assignment = new Role.Assignment(role.id(), a.principalType(), a.principalId());
            if (!roles.isAssigned(role.id(), a.principalType(), a.principalId())) requirePrincipal(scope.changesetId(), assignment);
            wanted.add(assignment);
        }
        String newVersion = changesets.holdForChange(scope, key(role.id()), version);
        // Read again under the lock: what the role is now, which the version check has just vouched for.
        roles = roles(scope.changesetId());
        if (!role.equals(roles.find(role.id()).orElseThrow())) {
            Optional<RoleOverride> existing = override(scope.changesetId(), role.id());
            boolean created = existing.map(RoleOverride::created).orElse(false);
            long base = existing.map(RoleOverride::basePosition).orElseGet(changeLog::latestPosition);
            store.putRole(scope.changesetId(), new RoleOverride(role.id(), role.itemTypeId(), created, false, role, base));
            changesetLog.append(scope.changesetId(), "role.updated", key(role.id()), List.of(role.id(), role.itemTypeId()),
                    Map.of("name", before.get().name()), Map.of("name", role.name()));
        }
        Set<Role.Assignment> held = Set.copyOf(roles.assignmentsOf(role.id()));
        wanted.stream().filter(a -> !held.contains(a)).forEach(a -> writeAssignment(scope.changesetId(), a, true));
        held.stream().filter(a -> !wanted.contains(a)).forEach(a -> writeAssignment(scope.changesetId(), a, false));
        return Optional.of(new VersionedRole(role, List.copyOf(wanted), newVersion));
    }

    /**
     * Deletes a role in the changeset, against the version it was read at; one it made is simply gone, with its
     * assignments. Empty when it has no such role.
     *
     * @param scope the changeset
     * @param roleId the role
     * @param version the version it was read at
     * @return the new version, or empty
     */
    @Transactional
    public Optional<String> delete(ChangesetScope scope, UUID roleId, String version) {
        Optional<Role> role = roles(scope.changesetId()).find(roleId);
        if (role.isEmpty()) return Optional.empty();
        String newVersion = changesets.holdForChange(scope, key(roleId), version);
        Optional<RoleOverride> existing = override(scope.changesetId(), roleId);
        store.removeAssignmentsOf(scope.changesetId(), roleId);
        if (existing.map(RoleOverride::created).orElse(false)) {
            store.removeRole(scope.changesetId(), roleId);
        } else {
            long base = existing.map(RoleOverride::basePosition).orElseGet(changeLog::latestPosition);
            store.putRole(scope.changesetId(), new RoleOverride(roleId, role.get().itemTypeId(), false, true, null, base));
        }
        changesetLog.append(scope.changesetId(), "role.deleted", key(roleId), List.of(roleId, role.get().itemTypeId()),
                Map.of("name", role.get().name()), null);
        return Optional.of(newVersion);
    }

    /** An assignment as the changeset will have it: an override where it differs from live, none where it doesn't. */
    private void writeAssignment(UUID changesetId, Role.Assignment a, boolean assigned) {
        boolean live = liveRoles.getAssignments(a.roleId()).contains(a);
        if (live == assigned) store.removeAssignment(changesetId, a.roleId(), a.principalType(), a.principalId());
        else store.putAssignment(changesetId, new AssignmentOverride(a.roleId(), a.principalType(), a.principalId(), assigned, live));
        Map<String, Object> assignment = Map.of("principalType", a.principalType(), "principalId", a.principalId());
        changesetLog.append(changesetId, assigned ? "role.assigned" : "role.unassigned", key(a.roleId()), List.of(a.roleId(), a.principalId()),
                assigned ? null : assignment, assigned ? assignment : null);
    }

    private void requirePrincipal(UUID changesetId, Role.Assignment a) {
        if (!principalExists(changesetId, a.principalType(), a.principalId())) {
            throw new IllegalArgumentException("No such " + ("USER".equals(a.principalType()) ? "user" : "group"));
        }
    }

    // --- Against live ---

    /**
     * What the changeset changes in roles and assignments, each with what needs settling against live now.
     *
     * @param changesetId the changeset
     * @return the changes
     */
    public RoleChanges changes(UUID changesetId) {
        ChangesetRoles roles = roles(changesetId);
        List<RoleChange> roleChanges = new ArrayList<>();
        for (RoleOverride o : store.roleOverrides(changesetId)) {
            Optional<Role> live = liveRoles.findRole(o.roleId());
            String name = o.role() != null ? o.role().name() : live.map(Role::name).orElse("?");
            roleChanges.add(new RoleChange(o.roleId(), o.itemTypeId(), name, changeOf(o), reasons(changesetId, o, live, roles),
                    changesets.versionOf(changesetId, key(o.roleId()))));
        }
        List<AssignmentChange> assignmentChanges = store.assignmentOverrides(changesetId).stream()
                .map(a -> assignmentChange(changesetId, roles, a)).toList();
        return new RoleChanges(roleChanges, assignmentChanges);
    }

    private static String changeOf(RoleOverride o) {
        if (o.created()) return CREATED;
        return o.deleted() ? DELETED : UPDATED;
    }

    private AssignmentChange assignmentChange(UUID changesetId, ChangesetRoles roles, AssignmentOverride a) {
        String roleName = roles.find(a.roleId()).map(Role::name).orElseGet(() -> liveRoles.findRole(a.roleId()).map(Role::name).orElse("?"));
        List<OverrideReason> reasons = new ArrayList<>();
        if (roles.find(a.roleId()).isEmpty()) {
            reasons.add(OverrideReason.of(ReasonKind.ROLE_GONE, "The role is gone.", OverrideResolution.ABANDON));
        } else if (a.assigned() && !principalExists(changesetId, a.principalType(), a.principalId())) {
            reasons.add(new OverrideReason(ReasonKind.PRINCIPAL_GONE.name(), "The " + ("USER".equals(a.principalType()) ? "user" : "group") + " is gone.",
                    List.of(OverrideResolution.ABANDON)));
        }
        return new AssignmentChange(a.roleId(), roleName, a.principalType(), a.principalId(), a.assigned(), reasons,
                changesets.versionOf(changesetId, key(a.roleId())));
    }

    /**
     * How many reasons there are to settle before the changeset can be applied.
     *
     * @param changesetId the changeset
     * @return how many
     */
    public int unreconciled(UUID changesetId) {
        RoleChanges changes = changes(changesetId);
        return changes.roles().stream().mapToInt(r -> r.reconcile().size()).sum()
                + changes.assignments().stream().mapToInt(a -> a.reconcile().size()).sum();
    }

    /**
     * Settles a role change (principal null) or an assignment change. KEEP: the changeset's role stands, based on live
     * as it is now. USE_LIVE or ABANDON: the changeset's change goes.
     *
     * @param scope the changeset
     * @param roleId the role
     * @param principalType USER or USER_GROUP; null for a role change
     * @param principalId the principal; null for a role change
     * @param resolution how to settle it
     * @param version the version it was read at
     * @return the new version
     */
    @Transactional
    public String reconcile(ChangesetScope scope, UUID roleId, @Nullable String principalType, @Nullable UUID principalId, OverrideResolution resolution,
                            String version) {
        String newVersion = changesets.holdForChange(scope, key(roleId), version);
        if (principalId != null) {
            if (resolution == OverrideResolution.KEEP) throw new IllegalArgumentException("an assignment change can only be abandoned");
            store.removeAssignment(scope.changesetId(), roleId, principalType, principalId);
        } else {
            RoleOverride o = override(scope.changesetId(), roleId).orElseThrow(ChangesetNotFoundException::new);
            if (resolution == OverrideResolution.KEEP) {
                if (liveRoles.findRole(roleId).isEmpty() && !o.created()) {
                    throw new IllegalArgumentException("live deleted the role: abandon the change, or make the role again");
                }
                store.putRole(scope.changesetId(), new RoleOverride(o.roleId(), o.itemTypeId(), o.created(), o.deleted(), o.role(), changeLog.latestPosition()));
            } else {
                store.removeRole(scope.changesetId(), roleId);
                if (o.created()) store.removeAssignmentsOf(scope.changesetId(), roleId);
            }
        }
        changesetLog.append(scope.changesetId(), "role.reconciled", key(roleId), List.of(roleId), null, Map.of("resolution", resolution.name()));
        return newVersion;
    }

    // --- Applying ---

    /**
     * Writes the changeset's roles and assignments to live, through RoleService (part of ChangesetApplyService.apply's
     * transaction): new roles first, then changed ones, then assignments, then deletions.
     *
     * @param changesetId the changeset
     * @return what was applied
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public List<Applied> apply(UUID changesetId) {
        List<RoleOverride> overrides = store.roleOverrides(changesetId);
        List<Applied> applied = new ArrayList<>();
        overrides.stream().filter(RoleOverride::created).forEach(o -> applied.add(applyCreate(o)));
        overrides.stream().filter(o -> !o.created() && !o.deleted()).forEach(o -> applied.add(applyUpdate(o)));
        store.assignmentOverrides(changesetId).forEach(a -> applied.add(applyAssignment(a)));
        overrides.stream().filter(RoleOverride::deleted).forEach(o -> applied.add(applyDelete(o)));
        return applied;
    }

    private Applied applyCreate(RoleOverride o) {
        roleService.createRole(o.role());
        return new Applied(o.roleId(), o.role().name(), CREATED, APPLIED);
    }

    private Applied applyUpdate(RoleOverride o) {
        return new Applied(o.roleId(), o.role().name(), UPDATED, roleService.updateRole(o.role()).isPresent() ? APPLIED : DROPPED);
    }

    private Applied applyAssignment(AssignmentOverride a) {
        String change = a.assigned() ? "ASSIGNED" : "UNASSIGNED";
        String name = liveRoles.findRole(a.roleId()).map(Role::name).orElse(null);
        if (name == null) return new Applied(a.roleId(), "?", change, DROPPED);
        boolean did = a.assigned() ? roleService.assign(a.roleId(), a.principalType(), a.principalId())
                : roleService.unassign(a.roleId(), a.principalType(), a.principalId());
        return new Applied(a.roleId(), name, change, did ? APPLIED : ALREADY_LIVE);
    }

    private Applied applyDelete(RoleOverride o) {
        String name = liveRoles.findRole(o.roleId()).map(Role::name).orElse("?");
        return new Applied(o.roleId(), name, DELETED, roleService.deleteRole(o.roleId()) ? APPLIED : ALREADY_LIVE);
    }

    // --- Helpers ---

    private List<OverrideReason> reasons(UUID changesetId, RoleOverride o, Optional<Role> live, ChangesetRoles roles) {
        List<OverrideReason> reasons = new ArrayList<>();
        if (!o.created()) {
            if (live.isEmpty()) {
                if (!o.deleted()) reasons.add(OverrideReason.of(ReasonKind.ROLE_GONE, "Live has deleted this role.", OverrideResolution.ABANDON));
                return reasons;
            }
            List<String> since = changeLog.entriesFor(key(o.roleId()), o.basePosition()).stream()
                    .map(org.ntrloc.graph.configuration.changelog.ChangeEntries.Entry::kind).filter(ROLE_EDITS::contains).toList();
            if (!since.isEmpty()) {
                reasons.add(new OverrideReason(ReasonKind.CONFLICT.name(), "Live has changed this role since the changeset's change was made.",
                        List.of(OverrideResolution.KEEP, OverrideResolution.USE_LIVE)));
            }
        }
        if (o.role() != null) {
            List<Problem> problems = validator.check(o.role(), categories(changesetId));
            if (!problems.isEmpty()) {
                reasons.add(new OverrideReason(ReasonKind.INVALID.name(), "It no longer fits: " + String.join("; ", problems.stream().map(Problem::message).toList()),
                        List.of(OverrideResolution.ABANDON)));
            }
            if (nameTaken(roles, o.role())) {
                reasons.add(OverrideReason.of(ReasonKind.NAME_TAKEN, "Another role of this type is called \"" + o.role().name() + "\".", OverrideResolution.ABANDON));
            }
        }
        return reasons;
    }

    /** The categories as the changeset has them: a role may name one it makes. */
    private List<org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord> categories(UUID changesetId) {
        return ChangesetCategories.of(liveCategories.getAllCategories(), categoryOverrides.categoryOverrides(changesetId)).categories();
    }

    private void requireValid(UUID changesetId, Role role) {
        List<Problem> problems = new ArrayList<>(validator.check(role, categories(changesetId)));
        if (nameTaken(roles(changesetId), role)) problems.add(new Problem("name", "this item type already has a role with that name"));
        if (!problems.isEmpty()) throw new InvalidRoleException(problems);
    }

    private static boolean nameTaken(ChangesetRoles roles, Role role) {
        return roles.forItemType(role.itemTypeId()).stream().anyMatch(r -> !r.id().equals(role.id()) && r.name().equals(role.name()));
    }

    private boolean principalExists(UUID changesetId, String principalType, UUID principalId) {
        return "USER".equals(principalType) ? users.findUserById(principalId).isPresent() : groups.view(changesetId).find(principalId).isPresent();
    }

    private Optional<RoleOverride> override(UUID changesetId, UUID roleId) {
        return store.roleOverrides(changesetId).stream().filter(o -> o.roleId().equals(roleId)).findFirst();
    }

    private static String key(UUID roleId) {
        return ROLE_KEY_PREFIX + roleId;
    }

    // --- Cloning ---

    /**
     * The roles the changeset creates.
     *
     * @param changesetId the changeset
     * @return the roles' ids
     */
    public Set<UUID> createdRoleIds(UUID changesetId) {
        Set<UUID> ids = new HashSet<>();
        store.roleOverrides(changesetId).stream().filter(RoleOverride::created).forEach(o -> ids.add(o.roleId()));
        return ids;
    }

    /**
     * Copies the changeset's role overrides and assignments into its clone, created roles under their new ids.
     *
     * @param original the original
     * @param clone the clone
     * @param ids the clone's new ids
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void copyInto(UUID original, UUID clone, ChangesetIdMap ids) {
        for (RoleOverride o : store.roleOverrides(original)) {
            store.putRole(clone, new RoleOverride(ids.id(o.roleId()), o.itemTypeId(), o.created(), o.deleted(), ids.value(o.role(), Role.class),
                    o.basePosition()));
        }
        for (AssignmentOverride o : store.assignmentOverrides(original)) {
            store.putAssignment(clone, new AssignmentOverride(ids.id(o.roleId()), o.principalType(), ids.id(o.principalId()), o.assigned(),
                    o.baseAssigned()));
        }
    }
}
