/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import java.util.UUID;

/** Writing a changeset's role and assignment overrides: only ChangesetRoleService. */
public interface ChangesetRoleStoreWriter extends ChangesetRoleStoreReader {

    void putRole(UUID changesetId, RoleOverride override);

    void removeRole(UUID changesetId, UUID roleId);

    void putAssignment(UUID changesetId, AssignmentOverride override);

    void removeAssignment(UUID changesetId, UUID roleId, String principalType, UUID principalId);

    void removeAssignmentsOf(UUID changesetId, UUID roleId);
}
