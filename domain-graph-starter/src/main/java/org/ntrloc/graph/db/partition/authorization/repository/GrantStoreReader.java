package org.ntrloc.graph.db.partition.authorization.repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Reading the Grant Store: grant lookups for a principal (its own grants plus its groups'), and the
 * admin listings. Anything may read it. See GrantStore.
 */
public interface GrantStoreReader {

    // The item-type grants' permissions, as stored.
    String ITEM_TYPE_READ = "item-type:read";
    String ITEM_TYPE_CREATE = "item-type:create";

    record GrantRow(UUID grantId, UUID itemTypeId, String itemTypeName, String permission) {}


    // Raw grant rows, one per grantee.
    record ItemTypeGrantRow(String principalType, UUID principalId, String permission, UUID itemTypeId) {}

    record CategoryGrantRow(String principalType, UUID principalId, UUID categoryId, boolean itemCanRead, boolean itemCanDelete) {}

    record PropertyGrantRow(String principalType, UUID principalId, UUID categoryId, UUID propertyId, boolean canRead, boolean canWrite) {}

    record LinkPerspectiveGrantRow(String principalType, UUID principalId, UUID categoryId, UUID perspectiveId, boolean canCreate, boolean canRead, boolean canDelete) {}

    // The two existence-only grant kinds (transition:execute, state-machine:start): targetId is a
    // transition id or a state-machine id respectively.
    record CategoryScopedGrantRow(String principalType, UUID principalId, UUID categoryId, UUID targetId) {}

    record PropertyAccessRow(UUID propertyId, boolean canRead, boolean canWrite) {}

    record LinkPerspectiveAccessRow(UUID perspectiveId, boolean canCreate, boolean canRead, boolean canDelete) {}

    // The category grant's own item-level verbs (item_can_read / item_can_delete live directly on
    // category_grant, not a child table). No grant row at all == both false.
    record ItemLevelAccessRow(boolean canRead, boolean canDelete) {}

    // --- Grant lookups: a user's own grants unioned with each of their groups' ---

    boolean hasItemTypeGrant(UUID userId, Set<UUID> groupIds, UUID itemTypeId, String permission);

    Set<UUID> getGrantedItemTypeIds(UUID userId, Set<UUID> groupIds, String permission);

    Set<UUID> getGrantedItemReadCategoryIds(UUID userId, Set<UUID> groupIds);

    Set<UUID> getGrantedItemDeleteCategoryIds(UUID userId, Set<UUID> groupIds);

    /** categoryId -> property ids this category grants read for. */
    Map<UUID, Set<UUID>> getPropertyReadGrantsByCategory(UUID userId, Set<UUID> groupIds);

    Map<UUID, Set<UUID>> getPropertyWriteGrantsByCategory(UUID userId, Set<UUID> groupIds);

    Map<UUID, Set<UUID>> getLinkPropertyReadGrantsByCategory(UUID userId, Set<UUID> groupIds);

    Map<UUID, Set<UUID>> getLinkPropertyWriteGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /** categoryId -> perspective ids this category grants link:create for. */
    Map<UUID, Set<UUID>> getLinkPerspectiveCreateGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /** categoryId -> perspective ids this category grants link:read/traversal for. */
    Map<UUID, Set<UUID>> getLinkPerspectiveReadGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /** categoryId -> perspective ids this category grants link:delete for. */
    Map<UUID, Set<UUID>> getLinkPerspectiveDeleteGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /** categoryId -> transition ids this category grants transition:execute for. */
    Map<UUID, Set<UUID>> getTransitionExecuteGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /** categoryId -> state-machine ids this category grants state-machine:start for. */
    Map<UUID, Set<UUID>> getStateMachineStartGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /** A user's or group's own permissions -- not their groups'. */
    Set<Permission> getPermissions(String principalType, UUID principalId);

    /** Every live grant, as the lookups above answer them. Replaced whole on change. */
    GrantsView getGrantsView();

    // --- Admin listings, per grantee or category ---

    Optional<UUID> findItemTypeGrant(UUID itemTypeId, String principalType, UUID principalId, String permission);

    List<GrantRow> getItemTypeGrantsForPrincipal(String principalType, UUID principalId);

    List<GrantRow> getItemTypeGrantsForUserGroups(Set<UUID> groupIds);

    List<ItemTypeGrantRow> getAllItemTypeGrants();

    List<CategoryGrantRow> getAllCategoryGrants();

    Optional<UUID> findCategoryGrant(UUID categoryId, String principalType, UUID principalId);

    ItemLevelAccessRow getItemPermissionsForCategory(UUID categoryId, String principalType, UUID principalId);

    List<PropertyAccessRow> getPropertyGrantsForCategory(UUID categoryId, String principalType, UUID principalId);

    List<PropertyAccessRow> getLinkPropertyGrantsForCategory(UUID categoryId, String principalType, UUID principalId);

    List<LinkPerspectiveAccessRow> getLinkPerspectiveGrantsForCategory(UUID categoryId, String principalType, UUID principalId);

    Set<UUID> getTransitionGrantsForCategory(UUID categoryId, String principalType, UUID principalId);

    Set<UUID> getStateMachineStartGrantsForCategory(UUID categoryId, String principalType, UUID principalId);

}
