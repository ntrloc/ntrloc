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

    List<Role> held(UUID userId, Set<UUID> groupIds, UUID itemTypeId, Role.Kind kind);
}
