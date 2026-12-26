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
    String ITEM_TYPE_CREATE = "item-type:create";



    /** Raw grant rows, one per grantee. */
    record ItemTypeGrantRecord(String principalType, UUID principalId, String permission, UUID itemTypeId) {}

    record CategoryGrantRecord(String principalType, UUID principalId, UUID categoryId, boolean itemCanRead, boolean itemCanDelete) {}

    record PropertyGrantRecord(String principalType, UUID principalId, UUID categoryId, UUID propertyId, boolean canRead, boolean canWrite) {}

    record LinkPerspectiveGrantRecord(String principalType, UUID principalId, UUID categoryId, UUID perspectiveId, boolean canCreate, boolean canRead, boolean canDelete) {}
    /** An item–binary link's grant, through its perspective: create (attach), read, delete (detach). */
    record BinaryLinkGrantRecord(String principalType, UUID principalId, UUID categoryId, UUID perspectiveId, boolean canCreate, boolean canRead, boolean canDelete) {}

    /**
     * The two existence-only grant kinds (transition:execute, state-machine:start): targetId is a transition id or a
     * state-machine id respectively.
     */
    record CategoryScopedGrantRecord(String principalType, UUID principalId, UUID categoryId, UUID targetId) {}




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

    // --- Admin listings ---

    /** Type visibility and create, as rows: derived from roles (any role makes its type visible; a creator role allows create). */
    List<ItemTypeGrantRecord> getAllItemTypeGrants();

    List<CategoryGrantRecord> getAllCategoryGrants();
}
