/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;


import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The roles of a kind on an item type a user holds, directly or through one of these groups: live's, or a changeset's. */
@FunctionalInterface
public interface HeldRoles {

    /**
     * The roles of a kind on an item type held by a user, directly or through one of these groups.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param itemTypeId the item type
     * @param kind its kind
     * @return the roles
     */
    List<Role> held(UUID userId, Set<UUID> groupIds, UUID itemTypeId, Role.Kind kind);
}
