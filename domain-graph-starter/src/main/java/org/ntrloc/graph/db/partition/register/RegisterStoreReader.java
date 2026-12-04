package org.ntrloc.graph.db.partition.register;

import org.ntrloc.graph.access.FactResolver;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Reading the register: projections (as an {@link ExplicitProjection}), and the committed current values the
 * write side and category pipelines check against. Anything may read it. See RegisterStore for each method.
 */
public interface RegisterStoreReader extends FactResolver {

    RegisterRows query(ExplicitProjection projection);

    Optional<UUID> findItemTypeId(UUID itemId);

    /** The ids of the type's committed items, at most {@code limit}, in id order. */
    List<UUID> itemIdsOfType(UUID itemTypeId, int limit);

    /** How many committed items the type has. */
    long countItemsOfType(UUID itemTypeId);

    Map<UUID, Object> currentPropertiesById(UUID itemId, UUID itemTypeId);

    Map<UUID, Object> resolveMergedPropertiesById(UUID itemId, UUID itemTypeId, Map<UUID, Object> propertiesDiff);

    Map<UUID, UUID> currentStateIds(UUID itemId);

    Optional<UUID> findLinkTypeId(UUID linkId);

    boolean linkExists(UUID linkId);

    Optional<UUID> findExistingLinkId(RegisterLinkEndpoint endpointA, RegisterLinkEndpoint endpointB);

    List<RegisterLinkEndpoint> findLinkEndpoints(UUID linkId);

    Map<UUID, Object> currentLinkPropertiesById(UUID linkId, UUID linkTypeId);

    Map<UUID, Object> resolveMergedLinkPropertiesById(UUID linkId, UUID linkTypeId, Map<UUID, Object> propertiesDiff);

    int countLinksForPerspective(UUID itemId, UUID perspectiveId);

    List<RegisterLinkedItem> findLinksForItem(UUID itemId);

    /** Every category id assigned to this item. Reads register_item_category. */
    Set<UUID> getCategoryIdsForItem(UUID itemId);

    /** Every category id the item has, read from where `categories` says. */
    Set<UUID> getCategoryIdsForItem(UUID itemId, CategorySource categories);

    /** Category ids per item for a whole page at once -- one query, not one per item. */
    Map<UUID, Set<UUID>> getCategoryIdsForItems(Set<UUID> itemIds);

    /** A committed link from an item: the link, and the item at its other end. */
    record RegisterLinkedItem(UUID linkId, UUID connectedItemId) {}
}
