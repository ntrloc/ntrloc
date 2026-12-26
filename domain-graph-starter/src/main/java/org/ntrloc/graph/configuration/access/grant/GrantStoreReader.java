/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Reading the Grant Store: grant lookups for a principal (its own grants plus its groups'), and the
 * admin listings. Anything may read it. See GrantStore.
 */
public interface GrantStoreReader {

    /** Type-level permissions, as the grants view names them (derived from roles). */
    String ITEM_TYPE_READ = "item-type:read";
    /** The type-level create permission. */
    String ITEM_TYPE_CREATE = "item-type:create";



    /**
     * Raw grant rows, one per grantee.
     *
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @param permission the permission
     * @param itemTypeId the item type
     */
    record ItemTypeGrantRecord(String principalType, UUID principalId, String permission, UUID itemTypeId) {}

    /**
     * A category grant row.
     *
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @param categoryId the category
     * @param itemCanRead whether items may be read
     * @param itemCanDelete whether items may be deleted
     */
    record CategoryGrantRecord(String principalType, UUID principalId, UUID categoryId, boolean itemCanRead, boolean itemCanDelete) {}

    /**
     * A property grant row.
     *
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @param categoryId the category
     * @param propertyId the property
     * @param canRead whether it may be read
     * @param canWrite whether it may be written
     */
    record PropertyGrantRecord(String principalType, UUID principalId, UUID categoryId, UUID propertyId, boolean canRead, boolean canWrite) {}

    /**
     * An item link list grant row.
     *
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @param categoryId the category
     * @param perspectiveId the perspective
     * @param canCreate whether links may be made
     * @param canRead whether it may be read
     * @param canDelete whether links may be removed
     */
    record LinkPerspectiveGrantRecord(String principalType, UUID principalId, UUID categoryId, UUID perspectiveId, boolean canCreate, boolean canRead, boolean canDelete) {}
    /**
     * An item–binary link's grant, through its perspective: create (attach), read, delete (detach).
     *
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @param categoryId the category
     * @param perspectiveId the perspective
     * @param canCreate whether links may be made
     * @param canRead whether it may be read
     * @param canDelete whether links may be removed
     */
    record BinaryLinkGrantRecord(String principalType, UUID principalId, UUID categoryId, UUID perspectiveId, boolean canCreate, boolean canRead, boolean canDelete) {}

    /**
     * The two existence-only grant kinds (transition:execute, state-machine:start): targetId is a transition id or a
     * state-machine id respectively.
     *
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @param categoryId the category
     * @param targetId the transition or state machine
     */
    record CategoryScopedGrantRecord(String principalType, UUID principalId, UUID categoryId, UUID targetId) {}




    // --- Grant lookups: a user's own grants unioned with each of their groups' ---

    /**
     * Whether a user, or one of their groups, has a type-level permission.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param itemTypeId the item type
     * @param permission the permission
     * @return whether they have
     */
    boolean hasItemTypeGrant(UUID userId, Set<UUID> groupIds, UUID itemTypeId, String permission);

    /**
     * The item types a user, or one of their groups, has a type-level permission on.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @param permission the permission
     * @return the types' ids
     */
    Set<UUID> getGrantedItemTypeIds(UUID userId, Set<UUID> groupIds, String permission);

    /**
     * The categories a user may read items through.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the categories' ids
     */
    Set<UUID> getGrantedItemReadCategoryIds(UUID userId, Set<UUID> groupIds);

    /**
     * The categories a user may delete items through.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the categories' ids
     */
    Set<UUID> getGrantedItemDeleteCategoryIds(UUID userId, Set<UUID> groupIds);

    /**
     * categoryId -> property ids this category grants read for.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the property ids, by category
     */
    Map<UUID, Set<UUID>> getPropertyReadGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /**
     * categoryId -> property ids this category grants write for.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the property ids, by category
     */
    Map<UUID, Set<UUID>> getPropertyWriteGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /**
     * categoryId -> link property ids this category grants read for.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the property ids, by category
     */
    Map<UUID, Set<UUID>> getLinkPropertyReadGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /**
     * categoryId -> link property ids this category grants write for.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the property ids, by category
     */
    Map<UUID, Set<UUID>> getLinkPropertyWriteGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /**
     * categoryId -> perspective ids this category grants link:create for.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the perspective ids, by category
     */
    Map<UUID, Set<UUID>> getLinkPerspectiveCreateGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /**
     * categoryId -> perspective ids this category grants link:read/traversal for.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the perspective ids, by category
     */
    Map<UUID, Set<UUID>> getLinkPerspectiveReadGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /**
     * categoryId -> perspective ids this category grants link:delete for.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the perspective ids, by category
     */
    Map<UUID, Set<UUID>> getLinkPerspectiveDeleteGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /**
     * categoryId -> transition ids this category grants transition:execute for.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the transition ids, by category
     */
    Map<UUID, Set<UUID>> getTransitionExecuteGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /**
     * categoryId -> state-machine ids this category grants state-machine:start for.
     *
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the state machine ids, by category
     */
    Map<UUID, Set<UUID>> getStateMachineStartGrantsByCategory(UUID userId, Set<UUID> groupIds);

    /**
     * A user's or group's own permissions -- not their groups'.
     *
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @return the permissions
     */
    Set<Permission> getPermissions(String principalType, UUID principalId);

    /**
     * Every live grant, as the lookups above answer them. Replaced whole on change.
     *
     * @return the grants
     */
    GrantsView getGrantsView();

    // --- Admin listings ---

    /**
     * Type visibility and create, as rows: derived from roles (any role makes its type visible; a creator role allows create).
     *
     * @return the rows
     */
    List<ItemTypeGrantRecord> getAllItemTypeGrants();

    /**
     * Every category grant, as rows.
     *
     * @return the rows
     */
    List<CategoryGrantRecord> getAllCategoryGrants();
}
