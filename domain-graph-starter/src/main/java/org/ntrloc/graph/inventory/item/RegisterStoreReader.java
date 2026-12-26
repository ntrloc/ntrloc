/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import org.ntrloc.graph.configuration.access.lang.FactResolver;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Reading the register's committed current values, as the write side and category pipelines check against them.
 * Anything may read it. See RegisterStore for each method; projections go through RegisterQueryExecutor.
 */
public interface RegisterStoreReader extends FactResolver {

    /**
     * An item's type.
     *
     * @param itemId the item
     * @return its type, or empty if there's no such item
     */
    Optional<UUID> findItemTypeId(UUID itemId);

    /**
     * findItemTypeId for many items at once (unknown ones left out).
     *
     * @param itemIds the items
     * @return their types, by item
     */
    Map<UUID, UUID> itemTypeIds(java.util.Collection<UUID> itemIds);

    /**
     * The committed values of these items of one type, by item then property id.
     *
     * @param itemTypeId the type
     * @param itemIds the items
     * @return their values
     */
    Map<UUID, Map<UUID, Object>> committedValues(UUID itemTypeId, java.util.Collection<UUID> itemIds);

    /**
     * These links' committed property values, by link id, then property id.
     *
     * @param linkTypeId the link type
     * @param linkIds the links
     * @return their values
     */
    Map<UUID, Map<UUID, Object>> committedLinkValues(UUID linkTypeId, java.util.Collection<UUID> linkIds);


    /**
     * The ids of the type's committed items, at most {@code limit}, in id order.
     *
     * @param itemTypeId the type
     * @param limit at most this many
     * @return the ids
     */
    List<UUID> itemIdsOfType(UUID itemTypeId, int limit);

    /**
     * How many committed items the type has.
     *
     * @param itemTypeId the type
     * @return how many
     */
    long countItemsOfType(UUID itemTypeId);

    /**
     * An item's committed values.
     *
     * @param itemId the item
     * @param itemTypeId its type
     * @return the values, by property id
     */
    Map<UUID, Object> currentPropertiesById(UUID itemId, UUID itemTypeId);

    /**
     * currentPropertiesById for many items of one type at once.
     *
     * @param itemTypeId the type
     * @param itemIds the items
     * @return their values, by item
     */
    Map<UUID, Map<UUID, Object>> currentPropertiesById(UUID itemTypeId, java.util.Collection<UUID> itemIds);

    /**
     * How many of the type's items hold a value for the property.
     *
     * @param itemTypeId the type
     * @param propertyId the property
     * @return how many
     */
    long countItemsHolding(UUID itemTypeId, UUID propertyId);

    /**
     * An item's values with a diff applied.
     *
     * @param itemId the item
     * @param itemTypeId its type
     * @param propertiesDiff the diff, by property id
     * @return the values, by property id
     */
    Map<UUID, Object> resolveMergedPropertiesById(UUID itemId, UUID itemTypeId, Map<UUID, Object> propertiesDiff);

    /**
     * An item's current states.
     *
     * @param itemId the item
     * @return the state, by state machine id
     */
    Map<UUID, UUID> currentStateIds(UUID itemId);

    /**
     * A link's type.
     *
     * @param linkId the link
     * @return its type, or empty if there's no such link
     */
    Optional<UUID> findLinkTypeId(UUID linkId);

    /**
     * Whether a link exists.
     *
     * @param linkId the link
     * @return whether it does
     */
    boolean linkExists(UUID linkId);

    /**
     * The link between these two ends, if there is one.
     *
     * @param endpointA one end
     * @param endpointB the other end
     * @return the link, or empty
     */
    Optional<UUID> findExistingLinkId(RegisterLinkEndpoint endpointA, RegisterLinkEndpoint endpointB);

    /**
     * A link's two ends.
     *
     * @param linkId the link
     * @return the ends
     */
    List<RegisterLinkEndpoint> findLinkEndpoints(UUID linkId);

    /**
     * A link's committed values.
     *
     * @param linkId the link
     * @param linkTypeId its type
     * @return the values, by property id
     */
    Map<UUID, Object> currentLinkPropertiesById(UUID linkId, UUID linkTypeId);

    /**
     * A link's values with a diff applied.
     *
     * @param linkId the link
     * @param linkTypeId its type
     * @param propertiesDiff the diff, by property id
     * @return the values, by property id
     */
    Map<UUID, Object> resolveMergedLinkPropertiesById(UUID linkId, UUID linkTypeId, Map<UUID, Object> propertiesDiff);

    /**
     * How many committed links an item has on a perspective.
     *
     * @param itemId the item
     * @param perspectiveId the perspective
     * @return how many
     */
    int countLinksForPerspective(UUID itemId, UUID perspectiveId);

    /**
     * How many committed links of the type hold a value for the property.
     *
     * @param linkTypeId the link type
     * @param propertyId the property
     * @return how many
     */
    long countLinksHolding(UUID linkTypeId, UUID propertyId);

    /**
     * How many committed links of the type there are.
     *
     * @param linkTypeId the link type
     * @return how many
     */
    long countLinksOfType(UUID linkTypeId);

    /**
     * How many committed items of the type have fewer than {@code limit} links on the perspective (more, when {@code above}).
     *
     * @param itemTypeId the type
     * @param perspectiveId the perspective
     * @param above whether to count items with more links, rather than fewer
     * @param limit the link count
     * @return how many
     */
    long countItemsByLinkCount(UUID itemTypeId, UUID perspectiveId, boolean above, int limit);

    /**
     * countLinksForPerspective for many items at once: each item's committed links on the perspective (items with none left out).
     *
     * @param itemIds the items
     * @param perspectiveId the perspective
     * @return the counts, by item
     */
    Map<UUID, Integer> countLinksForPerspective(java.util.Collection<UUID> itemIds, UUID perspectiveId);

    /**
     * An item's committed links.
     *
     * @param itemId the item
     * @return the links
     */
    List<RegisterLinkedItem> findLinksForItem(UUID itemId);

    /**
     * FactResolver.linkedItemIds for many items at once: each item's linked items (items with none left out).
     *
     * @param itemIds the items
     * @param linkPerspectiveId the perspective
     * @return the linked items, by item
     */
    Map<UUID, List<UUID>> linkedItemIds(java.util.Collection<UUID> itemIds, UUID linkPerspectiveId);

    /**
     * Every category id assigned to this item. Reads register_item_category.
     *
     * @param itemId the item
     * @return the categories
     */
    Set<UUID> getCategoryIdsForItem(UUID itemId);

    /**
     * Every category id the item has, read from where {@code categories} says.
     *
     * @param itemId the item
     * @param categories where categories come from
     * @return the categories
     */
    Set<UUID> getCategoryIdsForItem(UUID itemId, CategorySource categories);

    /**
     * Category ids per item for a whole page at once -- one query, not one per item.
     *
     * @param itemIds the items
     * @return the categories, by item
     */
    Map<UUID, Set<UUID>> getCategoryIdsForItems(Set<UUID> itemIds);

    /**
     * A committed link from an item: the link, and the item at its other end.
     *
     * @param linkId the link
     * @param connectedItemId the item at its other end
     */
    record RegisterLinkedItem(UUID linkId, UUID connectedItemId) {}
}
