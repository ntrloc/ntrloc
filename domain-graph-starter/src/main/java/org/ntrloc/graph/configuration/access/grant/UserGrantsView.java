/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

// One user's effective grants -- their own and their groups' -- taken from a GrantsView (live's, or a
// draft's) once per request and asked every permission question that request has. The may* methods
// are the rules; the sets and maps are there too because projections push some of them into SQL (the
// item:read semi-join) or apply them in bulk to a page of items. See docs/ntrloc-acl-design-notes.md
// "Request-scoped permission context".
//
// Categories apply to items only, so each category-scoped question takes the categories on the item concerned
// (for a link, its source item) as a lookup, made only when the answer depends on them: never for an
// admin. An admin's view allows everything and its sets are empty: check isAdmin() before reading them.
public record UserGrantsView(
        boolean isAdmin,
        Set<UUID> readableItemTypeIds,
        Set<UUID> creatableItemTypeIds,
        Set<UUID> grantedItemReadCategoryIds,
        Set<UUID> itemDeleteGrantedCategoryIds,
        Map<UUID, Set<UUID>> propertyReadGrantsByCategory,
        Map<UUID, Set<UUID>> propertyWriteGrantsByCategory,
        Map<UUID, Set<UUID>> linkPropertyReadGrantsByCategory,
        Map<UUID, Set<UUID>> linkPropertyWriteGrantsByCategory,
        Map<UUID, Set<UUID>> linkPerspectiveCreateGrantsByCategory,
        Map<UUID, Set<UUID>> linkPerspectiveReadGrantsByCategory,
        Map<UUID, Set<UUID>> linkPerspectiveDeleteGrantsByCategory,
        Map<UUID, Set<UUID>> transitionExecuteGrantsByCategory,
        Map<UUID, Set<UUID>> stateMachineStartGrantsByCategory,
        BinaryLinkGrants binaryLinks
) {
    /**
     * Item–binary link grants, by the item's category: perspective ids it may create (attach), read and delete (detach)
     * through, and binary link property ids it may read and write.
     */
    public record BinaryLinkGrants(Map<UUID, Set<UUID>> createByCategory, Map<UUID, Set<UUID>> readByCategory,
                                   Map<UUID, Set<UUID>> deleteByCategory, Map<UUID, Set<UUID>> propertyReadByCategory,
                                   Map<UUID, Set<UUID>> propertyWriteByCategory) {
        public static final BinaryLinkGrants NONE = new BinaryLinkGrants(Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    public UserGrantsView {
        if (binaryLinks == null) binaryLinks = BinaryLinkGrants.NONE;
    }

    public static UserGrantsView forAdmin() {
        return new UserGrantsView(true, Set.of(), Set.of(), Set.of(), Set.of(),
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), BinaryLinkGrants.NONE);
    }

    /** Default deny: an item type with no item-type:read grant is invisible. */
    public boolean mayReadItemType(UUID itemTypeId) {
        return isAdmin || readableItemTypeIds.contains(itemTypeId);
    }

    public boolean mayCreateItemType(UUID itemTypeId) {
        return isAdmin || creatableItemTypeIds.contains(itemTypeId);
    }

    /** Default deny: an item carrying no category this user may read through is invisible. */
    public boolean mayReadItem(Supplier<Set<UUID>> itemCategoryIds) {
        return isAdmin || !Collections.disjoint(itemCategoryIds.get(), grantedItemReadCategoryIds);
    }

    public boolean mayDeleteItem(Supplier<Set<UUID>> itemCategoryIds) {
        return isAdmin || !Collections.disjoint(itemCategoryIds.get(), itemDeleteGrantedCategoryIds);
    }

    public boolean mayWriteProperty(Supplier<Set<UUID>> itemCategoryIds, UUID propertyId) {
        return isAdmin || anyCategoryGrants(propertyWriteGrantsByCategory, itemCategoryIds.get(), propertyId);
    }

    public boolean mayWriteLinkProperty(Supplier<Set<UUID>> sourceCategoryIds, UUID propertyId) {
        return isAdmin || anyCategoryGrants(linkPropertyWriteGrantsByCategory, sourceCategoryIds.get(), propertyId);
    }

    public boolean mayCreateLink(Supplier<Set<UUID>> sourceCategoryIds, UUID perspectiveId) {
        return isAdmin || anyCategoryGrants(linkPerspectiveCreateGrantsByCategory, sourceCategoryIds.get(), perspectiveId);
    }

    public boolean mayDeleteLink(Supplier<Set<UUID>> sourceCategoryIds, UUID perspectiveId) {
        return isAdmin || anyCategoryGrants(linkPerspectiveDeleteGrantsByCategory, sourceCategoryIds.get(), perspectiveId);
    }

    public boolean mayCreateBinaryLink(Supplier<Set<UUID>> itemCategoryIds, UUID perspectiveId) {
        return isAdmin || anyCategoryGrants(binaryLinks.createByCategory(), itemCategoryIds.get(), perspectiveId);
    }

    public boolean mayReadBinaryLink(Supplier<Set<UUID>> itemCategoryIds, UUID perspectiveId) {
        return isAdmin || anyCategoryGrants(binaryLinks.readByCategory(), itemCategoryIds.get(), perspectiveId);
    }

    public boolean mayDeleteBinaryLink(Supplier<Set<UUID>> itemCategoryIds, UUID perspectiveId) {
        return isAdmin || anyCategoryGrants(binaryLinks.deleteByCategory(), itemCategoryIds.get(), perspectiveId);
    }

    /**
     * Where this user may see binary links held: by category they may read items in, the binary link perspectives they
     * may read there. Null for an admin, who sees them all.
     */
    public @org.springframework.lang.Nullable Map<UUID, Set<UUID>> binaryLinkReadThrough() {
        if (isAdmin) return null;
        Map<UUID, Set<UUID>> readable = new java.util.HashMap<>();
        binaryLinks.readByCategory().forEach((category, perspectives) -> {
            if (grantedItemReadCategoryIds().contains(category)) readable.put(category, perspectives);
        });
        return readable;
    }

    public boolean mayReadBinaryLinkProperty(Supplier<Set<UUID>> itemCategoryIds, UUID propertyId) {
        return isAdmin || anyCategoryGrants(binaryLinks.propertyReadByCategory(), itemCategoryIds.get(), propertyId);
    }

    public boolean mayWriteBinaryLinkProperty(Supplier<Set<UUID>> itemCategoryIds, UUID propertyId) {
        return isAdmin || anyCategoryGrants(binaryLinks.propertyWriteByCategory(), itemCategoryIds.get(), propertyId);
    }

    public boolean mayStartStateMachine(Supplier<Set<UUID>> itemCategoryIds, UUID stateMachineId) {
        return isAdmin || anyCategoryGrants(stateMachineStartGrantsByCategory, itemCategoryIds.get(), stateMachineId);
    }

    public boolean mayExecuteTransition(Supplier<Set<UUID>> itemCategoryIds, UUID transitionId) {
        return isAdmin || anyCategoryGrants(transitionExecuteGrantsByCategory, itemCategoryIds.get(), transitionId);
    }

    private static boolean anyCategoryGrants(Map<UUID, Set<UUID>> grantsByCategory, Set<UUID> itemCategoryIds, UUID targetId) {
        for (UUID categoryId : itemCategoryIds) {
            if (grantsByCategory.getOrDefault(categoryId, Set.of()).contains(targetId)) return true;
        }
        return false;
    }
}
