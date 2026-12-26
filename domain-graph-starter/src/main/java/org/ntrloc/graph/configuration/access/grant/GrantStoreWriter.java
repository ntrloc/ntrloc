/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Writing the Grant Store. Grants are compiled from roles; nothing grants anything directly. See GrantStore. */
public interface GrantStoreWriter {

    /**
     * Replaces every grant compiled from this role with these, in the caller's transaction.
     *
     * @param roleId the role
     * @param grants the grants
     */
    void replaceRoleGrants(UUID roleId, List<CompiledGrant> grants);

    /** Reloads this node's view: rows went by a database cascade (a schema element or role deleted). */
    void reloadAfterCascade();

    /**
     * Every grant to these users or groups (principalType USER or USER_GROUP) -- as they're deleted.
     *
     * @param principalType USER or USER_GROUP
     * @param principalIds the principals
     */
    void deleteGrantsForPrincipals(String principalType, Collection<UUID> principalIds);
}
