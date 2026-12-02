package org.ntrloc.graph.db.partition.authorization.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Writing the Grant Store. Grants are compiled from roles (docs/ntrloc-roles-plan.md A.3); nothing grants
 * anything directly (A.4). See GrantStore.
 */
public interface GrantStoreWriter {

    /** Replaces every grant compiled from this role with these, in the caller's transaction. */
    void replaceRoleGrants(UUID roleId, List<CompiledGrant> grants);

    /** Every grant made against this category -- before the category itself is deleted. */
    void deleteGrantsForCategory(UUID categoryId);

    /** Reloads this node's view: rows went by a database cascade (a schema element or role deleted). */
    void reloadAfterCascade();

    /** Every grant to these users or groups (principalType USER or USER_GROUP) -- as they're deleted. */
    void deleteGrantsForPrincipals(String principalType, Collection<UUID> principalIds);
}
