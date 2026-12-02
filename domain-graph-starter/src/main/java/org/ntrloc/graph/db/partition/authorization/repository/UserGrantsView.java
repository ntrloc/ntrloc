package org.ntrloc.graph.db.partition.authorization.repository;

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
        Map<UUID, Set<UUID>> stateMachineStartGrantsByCategory
) {
    public static UserGrantsView forAdmin() {
        return new UserGrantsView(true, Set.of(), Set.of(), Set.of(), Set.of(),
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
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
