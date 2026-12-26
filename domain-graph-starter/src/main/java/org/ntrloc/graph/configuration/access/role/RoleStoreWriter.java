/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Writing the Role Store: roles and who holds them. See RoleStore. */
public interface RoleStoreWriter {

    /**
     * Stores a new role with everything it includes; returns it with its id.
     *
     * @param role the role
     * @return the role, with its id
     */
    Role createRole(Role role);

    /**
     * Replaces the role's definition (by its id) with this one; false when there's no such role.
     *
     * @param role the role
     * @return whether there was one
     */
    boolean replaceRole(Role role);

    /**
     * False when there was no such role. Its assignments go with it.
     *
     * @param id the role
     * @return whether there was one
     */
    boolean deleteRole(UUID id);

    /**
     * Locks the role's row until the transaction ends, so changes to one role run one after another; false when
     * there's no such role.
     *
     * @param id the role
     * @return whether there is one
     */
    boolean lockRole(UUID id);

    /**
     * False when the principal already held the role.
     *
     * @param assignment the assignment
     * @return whether it was added
     */
    boolean addAssignment(Role.Assignment assignment);

    /**
     * False when the principal didn't hold the role.
     *
     * @param assignment the assignment
     * @return whether it was removed
     */
    boolean removeAssignment(Role.Assignment assignment);

    /**
     * Removes these users' or groups' assignments (as they're deleted); returns the roles they held.
     *
     * @param principalType USER or USER_GROUP
     * @param principalIds the principals
     * @return the roles' ids
     */
    Set<UUID> removeAssignmentsForPrincipals(String principalType, Collection<UUID> principalIds);
}
