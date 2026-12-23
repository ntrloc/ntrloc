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
     */
    record RoleOverride(UUID roleId, UUID itemTypeId, boolean created, boolean deleted, @Nullable Role role, long basePosition) {}

    /** An assignment the changeset makes (assigned) or takes away, with live's value when it was set. */
    record AssignmentOverride(UUID roleId, String principalType, UUID principalId, boolean assigned, boolean baseAssigned) {}

    List<RoleOverride> roleOverrides(UUID changesetId);

    List<AssignmentOverride> assignmentOverrides(UUID changesetId);
}
