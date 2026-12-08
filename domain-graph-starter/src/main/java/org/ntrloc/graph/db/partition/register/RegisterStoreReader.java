package org.ntrloc.graph.db.partition.register;

import org.ntrloc.graph.access.FactResolver;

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

    Optional<UUID> findItemTypeId(UUID itemId);

    /** findItemTypeId for many items at once (unknown ones left out). */
    Map<UUID, UUID> itemTypeIds(java.util.Collection<UUID> itemIds);

    /** The committed values of these items of one type, by item then property id; binary ones as binary id strings. */
    Map<UUID, Map<UUID, Object>> committedValues(UUID itemTypeId, java.util.Collection<UUID> itemIds);

    /** These links' committed property values, by link id, then property id. */
    Map<UUID, Map<UUID, Object>> committedLinkValues(UUID linkTypeId, java.util.Collection<UUID> linkIds);

    /** The item's current binary property values: binary id by property id. */
    Map<UUID, UUID> binaryPropertyValues(UUID itemId);

    /** The ids of the type's committed items, at most {@code limit}, in id order. */
    List<UUID> itemIdsOfType(UUID itemTypeId, int limit);

    /** How many committed items the type has. */
    long countItemsOfType(UUID itemTypeId);

    Map<UUID, Object> currentPropertiesById(UUID itemId, UUID itemTypeId);

    /** currentPropertiesById for many items of one type at once. */
    Map<UUID, Map<UUID, Object>> currentPropertiesById(UUID itemTypeId, java.util.Collection<UUID> itemIds);

    /** How many of the type's items hold a value for the property (a binary one held in register_binary_property). */
    long countItemsHolding(UUID itemTypeId, UUID propertyId, boolean binary);

    Map<UUID, Object> resolveMergedPropertiesById(UUID itemId, UUID itemTypeId, Map<UUID, Object> propertiesDiff);

    Map<UUID, UUID> currentStateIds(UUID itemId);

    Optional<UUID> findLinkTypeId(UUID linkId);

    boolean linkExists(UUID linkId);

    Optional<UUID> findExistingLinkId(RegisterLinkEndpoint endpointA, RegisterLinkEndpoint endpointB);

    List<RegisterLinkEndpoint> findLinkEndpoints(UUID linkId);

    Map<UUID, Object> currentLinkPropertiesById(UUID linkId, UUID linkTypeId);

    Map<UUID, Object> resolveMergedLinkPropertiesById(UUID linkId, UUID linkTypeId, Map<UUID, Object> propertiesDiff);

    int countLinksForPerspective(UUID itemId, UUID perspectiveId);

    /** How many committed links of the type hold a value for the property. */
    long countLinksHolding(UUID linkTypeId, UUID propertyId);

    /** How many committed links of the type there are. */
    long countLinksOfType(UUID linkTypeId);

    /** How many committed items of the type have fewer than `limit` links on the perspective (more, when `above`). */
    long countItemsByLinkCount(UUID itemTypeId, UUID perspectiveId, boolean above, int limit);

    /** countLinksForPerspective for many items at once: each item's committed links on the perspective (items with none left out). */
    Map<UUID, Integer> countLinksForPerspective(java.util.Collection<UUID> itemIds, UUID perspectiveId);

    List<RegisterLinkedItem> findLinksForItem(UUID itemId);

    /** FactResolver.linkedItemIds for many items at once: each item's linked items (items with none left out). */
    Map<UUID, List<UUID>> linkedItemIds(java.util.Collection<UUID> itemIds, UUID linkPerspectiveId);

    /** Every category id assigned to this item. Reads register_item_category. */
    Set<UUID> getCategoryIdsForItem(UUID itemId);

    /** Every category id the item has, read from where `categories` says. */
    Set<UUID> getCategoryIdsForItem(UUID itemId, CategorySource categories);

    /** Category ids per item for a whole page at once -- one query, not one per item. */
    Map<UUID, Set<UUID>> getCategoryIdsForItems(Set<UUID> itemIds);

    /** A committed link from an item: the link, and the item at its other end. */
    record RegisterLinkedItem(UUID linkId, UUID connectedItemId) {}
}
