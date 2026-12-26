/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Reading the Role Store: roles and who holds them. Anything may read it. See RoleStore. */
public interface RoleStoreReader {

    /**
     * A role.
     *
     * @param id the role
     * @return the role, or empty
     */
    Optional<Role> findRole(UUID id);

    /**
     * An item type's roles.
     *
     * @param itemTypeId the item type
     * @return the roles
     */
    List<Role> getRolesForItemType(UUID itemTypeId);

    /**
     * Every role.
     *
     * @return the roles
     */
    List<Role> getAllRoles();

    /**
     * Roles on item types that have been removed: dormant, with their type.
     *
     * @return the roles' ids
     */
    List<UUID> getRoleIdsOfRemovedItemTypes();

    /**
     * A role's assignments.
     *
     * @param roleId the role
     * @return the assignments
     */
    List<Role.Assignment> getAssignments(UUID roleId);

    /**
     * Every assignment.
     *
     * @return the assignments
     */
    List<Role.Assignment> getAllAssignments();

    /**
     * The roles of this kind on this item type that the user holds, directly or through one of these groups: from memory.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param itemTypeId the item type
     * @param kind its kind
     * @return the roles
     */
    List<Role> getHeldRoles(UUID userId, Set<UUID> groupIds, UUID itemTypeId, Role.Kind kind);
}
