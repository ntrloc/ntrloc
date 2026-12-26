/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.UUID;

/** Reading a changeset's role and assignment overrides (tables changeset_role, changeset_role_assignment). */
public interface ChangesetRoleStoreReader {

    /**
     * A role as the changeset has it: made by it (created), deleted by it (role null), or changed. basePosition: the
     * live changelog's position it was made against (or last reconciled with).
     *
     * @param roleId the role
     * @param itemTypeId the item type
     * @param created whether the changeset made it
     * @param deleted whether it deletes it
     * @param role the role; null when deleted
     * @param basePosition the live changelog position it's based on
     */
    record RoleOverride(UUID roleId, UUID itemTypeId, boolean created, boolean deleted, @Nullable Role role, long basePosition) {}

    /**
     * An assignment the changeset makes (assigned) or takes away, with live's value when it was set.
     *
     * @param roleId the role
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @param assigned whether the changeset assigns it
     * @param baseAssigned whether it was assigned in live when it was set
     */
    record AssignmentOverride(UUID roleId, String principalType, UUID principalId, boolean assigned, boolean baseAssigned) {}

    /**
     * A changeset's role overrides.
     *
     * @param changesetId the changeset
     * @return the overrides
     */
    List<RoleOverride> roleOverrides(UUID changesetId);

    /**
     * A changeset's assignment overrides.
     *
     * @param changesetId the changeset
     * @return the overrides
     */
    List<AssignmentOverride> assignmentOverrides(UUID changesetId);
}
