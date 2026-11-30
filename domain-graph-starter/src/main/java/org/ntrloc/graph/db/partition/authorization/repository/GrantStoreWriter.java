package org.ntrloc.graph.db.partition.authorization.repository;


import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Writing the Grant Store: item-type grants and category grants. See GrantStore. */
public interface GrantStoreWriter {
    /** One permission on or off, keeping the principal's other permissions as they are. */
    void setPermission(String principalType, UUID principalId, Permission permission, boolean value);

    void grantItemType(UUID itemTypeId, String principalType, UUID principalId, String permission);

    void grantItemTypeIfAbsent(UUID itemTypeId, String principalType, UUID principalId, String permission);

    void deleteItemTypeGrant(UUID grantId);

    UUID ensureCategoryGrant(UUID categoryId, String principalType, UUID principalId);

    void setItemPermissions(UUID categoryGrantId, boolean canRead, boolean canDelete);

    void grantPropertyAccess(UUID categoryGrantId, UUID propertyId, boolean canRead, boolean canWrite);

    void grantLinkPropertyAccess(UUID categoryGrantId, UUID propertyId, boolean canRead, boolean canWrite);

    void grantLinkPerspectiveAccess(UUID categoryGrantId, UUID perspectiveId, boolean canCreate, boolean canRead, boolean canDelete);

    void grantTransitionExecute(UUID categoryGrantId, UUID transitionId);

    void revokeTransitionExecute(UUID categoryGrantId, UUID transitionId);

    void grantStateMachineStart(UUID categoryGrantId, UUID stateMachineId);

    void revokeStateMachineStart(UUID categoryGrantId, UUID stateMachineId);

    void deleteCategoryGrant(UUID categoryGrantId);

    /** Every grant made against this category -- before the category itself is deleted. */
    void deleteGrantsForCategory(UUID categoryId);

    /** Reloads this node's view: grant rows went by a database cascade (a schema element deleted). */
    void reloadAfterCascade();

    /** Replaces every grant compiled from this role with these, in the caller's transaction. */
    void replaceRoleGrants(UUID roleId, List<CompiledGrant> grants);

    /** Every grant to these users or groups (principalType USER or USER_GROUP) -- as they're deleted. */
    void deleteGrantsForPrincipals(String principalType, Collection<UUID> principalIds);
}
