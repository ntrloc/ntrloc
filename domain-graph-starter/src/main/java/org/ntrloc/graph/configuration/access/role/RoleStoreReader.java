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

    Optional<Role> findRole(UUID id);

    List<Role> getRolesForItemType(UUID itemTypeId);

    List<Role> getAllRoles();

    /** Roles on item types that have been removed: dormant, with their type (docs/ntrloc-schema-evolution-plan.md decision 48). */
    List<UUID> getRoleIdsOfRemovedItemTypes();

    List<Role.Assignment> getAssignments(UUID roleId);

    List<Role.Assignment> getAllAssignments();

    /** The roles of this kind on this item type that the user holds, directly or through one of these groups: from memory. */
    List<Role> getHeldRoles(UUID userId, Set<UUID> groupIds, UUID itemTypeId, Role.Kind kind);
}
