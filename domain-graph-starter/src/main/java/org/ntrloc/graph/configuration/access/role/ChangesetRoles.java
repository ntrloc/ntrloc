/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;


import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Roles and assignments as a changeset has them: live's now, with its overrides applied. {@code changed} says how each
 * role it touches differs from live (CREATED, UPDATED, DELETED); a deleted role isn't among {@code roles}. {@code
 * assignmentChanged}: the roles whose assignments it changes.
 *
 * @param roles the roles
 * @param assignments the assignments
 * @param changed how each role it touches differs from live, by id
 * @param assignmentChanged the roles whose assignments it changes
 */
public record ChangesetRoles(List<Role> roles, List<Role.Assignment> assignments, Map<UUID, String> changed, Set<UUID> assignmentChanged) {

    /**
     * A role.
     *
     * @param roleId the role
     * @return the role, or empty
     */
    public Optional<Role> find(UUID roleId) {
        return roles.stream().filter(r -> r.id().equals(roleId)).findFirst();
    }

    /**
     * An item type's roles.
     *
     * @param itemTypeId the item type
     * @return the roles
     */
    public List<Role> forItemType(UUID itemTypeId) {
        return roles.stream().filter(r -> r.itemTypeId().equals(itemTypeId)).toList();
    }

    /**
     * A role's assignments.
     *
     * @param roleId the role
     * @return the assignments
     */
    public List<Role.Assignment> assignmentsOf(UUID roleId) {
        return assignments.stream().filter(a -> a.roleId().equals(roleId)).toList();
    }

    /**
     * As RoleStoreReader.getHeldRoles: the roles of a kind on the type held by the user or one of these groups.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param itemTypeId the item type
     * @param kind its kind
     * @return the roles
     */
    public List<Role> held(UUID userId, Set<UUID> groupIds, UUID itemTypeId, Role.Kind kind) {
        Set<UUID> held = assignments.stream()
                .filter(a -> "USER".equals(a.principalType()) ? a.principalId().equals(userId) : groupIds.contains(a.principalId()))
                .map(Role.Assignment::roleId).collect(java.util.stream.Collectors.toSet());
        return forItemType(itemTypeId).stream().filter(r -> r.kind() == kind && held.contains(r.id())).toList();
    }

    /**
     * Whether a principal holds a role directly.
     *
     * @param roleId the role
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @return whether it does
     */
    public boolean isAssigned(UUID roleId, String principalType, UUID principalId) {
        return assignments.contains(new Role.Assignment(roleId, principalType, principalId));
    }
}
