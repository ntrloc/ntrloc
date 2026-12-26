/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import java.util.UUID;

/** Writing a changeset's role and assignment overrides: only ChangesetRoleService. */
public interface ChangesetRoleStoreWriter extends ChangesetRoleStoreReader {

    /**
     * Stores a changeset's override of a role, replacing any before it.
     *
     * @param changesetId the changeset
     * @param override the override
     */
    void putRole(UUID changesetId, RoleOverride override);

    /**
     * Removes a changeset's override of a role.
     *
     * @param changesetId the changeset
     * @param roleId the role
     */
    void removeRole(UUID changesetId, UUID roleId);

    /**
     * Stores a changeset's override of an assignment, replacing any before it.
     *
     * @param changesetId the changeset
     * @param override the override
     */
    void putAssignment(UUID changesetId, AssignmentOverride override);

    /**
     * Removes a changeset's override of an assignment.
     *
     * @param changesetId the changeset
     * @param roleId the role
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     */
    void removeAssignment(UUID changesetId, UUID roleId, String principalType, UUID principalId);

    /**
     * Removes a changeset's overrides of a role's assignments.
     *
     * @param changesetId the changeset
     * @param roleId the role
     */
    void removeAssignmentsOf(UUID changesetId, UUID roleId);
}
