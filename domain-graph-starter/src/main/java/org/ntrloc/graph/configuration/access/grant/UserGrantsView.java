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

/**
 * One user's grants, their own and their groups', taken once per request; its may* methods are the rules. Category
 * questions take the item's categories as a lookup, made only when needed. An admin's allows everything, with empty
 * sets: check isAdmin() first.
 *
 * @param isAdmin whether the user is an admin
 * @param readableItemTypeIds the item types they may read
 * @param creatableItemTypeIds the item types they may create
 * @param grantedItemReadCategoryIds the categories they may read items through
 * @param itemDeleteGrantedCategoryIds the categories they may delete items through
 * @param propertyReadGrantsByCategory readable property ids, by category
 * @param propertyWriteGrantsByCategory writable property ids, by category
 * @param linkPropertyReadGrantsByCategory readable link property ids, by category
 * @param linkPropertyWriteGrantsByCategory writable link property ids, by category
 * @param linkPerspectiveCreateGrantsByCategory perspectives they may make links through, by category
 * @param linkPerspectiveReadGrantsByCategory perspectives they may read links through, by category
 * @param linkPerspectiveDeleteGrantsByCategory perspectives they may remove links through, by category
 * @param transitionExecuteGrantsByCategory transitions they may take, by category
 * @param stateMachineStartGrantsByCategory state machines they may start, by category
 * @param binaryLinks their binary link grants
 */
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
     *
     * @param createByCategory perspectives they may attach through, by category
     * @param readByCategory perspectives they may read through, by category
     * @param deleteByCategory perspectives they may detach through, by category
     * @param propertyReadByCategory binary link properties they may read, by category
     * @param propertyWriteByCategory binary link properties they may write, by category
     */
    public record BinaryLinkGrants(Map<UUID, Set<UUID>> createByCategory, Map<UUID, Set<UUID>> readByCategory,
                                   Map<UUID, Set<UUID>> deleteByCategory, Map<UUID, Set<UUID>> propertyReadByCategory,
                                   Map<UUID, Set<UUID>> propertyWriteByCategory) {
        public static final BinaryLinkGrants NONE = new BinaryLinkGrants(Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    /** Treats unset binary link grants as none. */
    public UserGrantsView {
        if (binaryLinks == null) binaryLinks = BinaryLinkGrants.NONE;
    }

    /**
     * An admin's view: allows everything.
     *
     * @return the view
     */
    public static UserGrantsView forAdmin() {
        return new UserGrantsView(true, Set.of(), Set.of(), Set.of(), Set.of(),
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), BinaryLinkGrants.NONE);
    }

    /**
     * Default deny: an item type with no item-type:read grant is invisible.
     *
     * @param itemTypeId the item type
     * @return whether they may
     */
    public boolean mayReadItemType(UUID itemTypeId) {
        return isAdmin || readableItemTypeIds.contains(itemTypeId);
    }

    /**
     * Whether the user may create items of a type.
     *
     * @param itemTypeId the item type
     * @return whether they may
     */
    public boolean mayCreateItemType(UUID itemTypeId) {
        return isAdmin || creatableItemTypeIds.contains(itemTypeId);
    }

    /**
     * Default deny: an item carrying no category this user may read through is invisible.
     *
     * @param itemCategoryIds the item's categories, looked up when needed
     * @return whether they may
     */
    public boolean mayReadItem(Supplier<Set<UUID>> itemCategoryIds) {
        return isAdmin || !Collections.disjoint(itemCategoryIds.get(), grantedItemReadCategoryIds);
    }

    /**
     * Whether the user may delete an item.
     *
     * @param itemCategoryIds the item's categories, looked up when needed
     * @return whether they may
     */
    public boolean mayDeleteItem(Supplier<Set<UUID>> itemCategoryIds) {
        return isAdmin || !Collections.disjoint(itemCategoryIds.get(), itemDeleteGrantedCategoryIds);
    }

    /**
     * Whether the user may write one of an item's properties.
     *
     * @param itemCategoryIds the item's categories, looked up when needed
     * @param propertyId the property
     * @return whether they may
     */
    public boolean mayWriteProperty(Supplier<Set<UUID>> itemCategoryIds, UUID propertyId) {
        return isAdmin || anyCategoryGrants(propertyWriteGrantsByCategory, itemCategoryIds.get(), propertyId);
    }

    /**
     * Whether the user may write one of a link's properties.
     *
     * @param sourceCategoryIds the link's source item's categories, looked up when needed
     * @param propertyId the property
     * @return whether they may
     */
    public boolean mayWriteLinkProperty(Supplier<Set<UUID>> sourceCategoryIds, UUID propertyId) {
        return isAdmin || anyCategoryGrants(linkPropertyWriteGrantsByCategory, sourceCategoryIds.get(), propertyId);
    }

    /**
     * Whether the user may make a link from an item through a perspective.
     *
     * @param sourceCategoryIds the link's source item's categories, looked up when needed
     * @param perspectiveId the perspective
     * @return whether they may
     */
    public boolean mayCreateLink(Supplier<Set<UUID>> sourceCategoryIds, UUID perspectiveId) {
        return isAdmin || anyCategoryGrants(linkPerspectiveCreateGrantsByCategory, sourceCategoryIds.get(), perspectiveId);
    }

    /**
     * Whether the user may remove a link from an item through a perspective.
     *
     * @param sourceCategoryIds the link's source item's categories, looked up when needed
     * @param perspectiveId the perspective
     * @return whether they may
     */
    public boolean mayDeleteLink(Supplier<Set<UUID>> sourceCategoryIds, UUID perspectiveId) {
        return isAdmin || anyCategoryGrants(linkPerspectiveDeleteGrantsByCategory, sourceCategoryIds.get(), perspectiveId);
    }

    /**
     * Whether the user may attach a binary to an item through a perspective.
     *
     * @param itemCategoryIds the item's categories, looked up when needed
     * @param perspectiveId the perspective
     * @return whether they may
     */
    public boolean mayCreateBinaryLink(Supplier<Set<UUID>> itemCategoryIds, UUID perspectiveId) {
        return isAdmin || anyCategoryGrants(binaryLinks.createByCategory(), itemCategoryIds.get(), perspectiveId);
    }

    /**
     * Whether the user may see an item's binary links through a perspective.
     *
     * @param itemCategoryIds the item's categories, looked up when needed
     * @param perspectiveId the perspective
     * @return whether they may
     */
    public boolean mayReadBinaryLink(Supplier<Set<UUID>> itemCategoryIds, UUID perspectiveId) {
        return isAdmin || anyCategoryGrants(binaryLinks.readByCategory(), itemCategoryIds.get(), perspectiveId);
    }

    /**
     * Whether the user may detach a binary from an item through a perspective.
     *
     * @param itemCategoryIds the item's categories, looked up when needed
     * @param perspectiveId the perspective
     * @return whether they may
     */
    public boolean mayDeleteBinaryLink(Supplier<Set<UUID>> itemCategoryIds, UUID perspectiveId) {
        return isAdmin || anyCategoryGrants(binaryLinks.deleteByCategory(), itemCategoryIds.get(), perspectiveId);
    }

    /**
     * Where this user may see binary links held: by category they may read items in, the binary link perspectives they
     * may read there. Null for an admin, who sees them all.
     *
     * @return the perspective ids, by category, or null
     */
    public @org.springframework.lang.Nullable Map<UUID, Set<UUID>> binaryLinkReadThrough() {
        if (isAdmin) return null;
        Map<UUID, Set<UUID>> readable = new java.util.HashMap<>();
        binaryLinks.readByCategory().forEach((category, perspectives) -> {
            if (grantedItemReadCategoryIds().contains(category)) readable.put(category, perspectives);
        });
        return readable;
    }

    /**
     * Whether the user may read one of an item's binary link properties.
     *
     * @param itemCategoryIds the item's categories, looked up when needed
     * @param propertyId the property
     * @return whether they may
     */
    public boolean mayReadBinaryLinkProperty(Supplier<Set<UUID>> itemCategoryIds, UUID propertyId) {
        return isAdmin || anyCategoryGrants(binaryLinks.propertyReadByCategory(), itemCategoryIds.get(), propertyId);
    }

    /**
     * Whether the user may write one of an item's binary link properties.
     *
     * @param itemCategoryIds the item's categories, looked up when needed
     * @param propertyId the property
     * @return whether they may
     */
    public boolean mayWriteBinaryLinkProperty(Supplier<Set<UUID>> itemCategoryIds, UUID propertyId) {
        return isAdmin || anyCategoryGrants(binaryLinks.propertyWriteByCategory(), itemCategoryIds.get(), propertyId);
    }

    /**
     * Whether the user may start a state machine on an item.
     *
     * @param itemCategoryIds the item's categories, looked up when needed
     * @param stateMachineId the state machine
     * @return whether they may
     */
    public boolean mayStartStateMachine(Supplier<Set<UUID>> itemCategoryIds, UUID stateMachineId) {
        return isAdmin || anyCategoryGrants(stateMachineStartGrantsByCategory, itemCategoryIds.get(), stateMachineId);
    }

    /**
     * Whether the user may take a transition on an item.
     *
     * @param itemCategoryIds the item's categories, looked up when needed
     * @param transitionId the transition
     * @return whether they may
     */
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
