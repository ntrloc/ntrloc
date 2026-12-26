/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**  Reading item–binary links as committed. See BinaryLinkRegister. */
public interface BinaryLinkRegisterReader {

    /**
     * A committed item–binary link.
     *
     * @param linkId the link
     * @return the link, or empty
     */
    Optional<BinaryLinkRegisterRecord> find(UUID linkId);

    /**
     * The item's binary links, oldest first.
     *
     * @param itemId the item
     * @return the links
     */
    List<BinaryLinkRegisterRecord> ofItem(UUID itemId);

    /**
     * The links the query asks for, each item's in the query's order.
     *
     * @param query the query
     * @return the links
     */
    List<BinaryLinkRegisterRecord> follow(BinaryLinkQuery query);

    /**
     * The items holding a binary, as the query asks, oldest link first, with how many there are in all.
     *
     * @param query the query
     * @return the page
     */
    LinkedItemsQuery.Page linkedItems(LinkedItemsQuery query);

    /**
     * A page of the binaries the query lets a caller attach, most recently attached or uploaded first.
     *
     * @param query the query
     * @return the page
     */
    AttachableBinariesQuery.Page attachable(AttachableBinariesQuery query);

    /**
     * Whether the caller could attach this binary: held by an item of these types through a binary link they may read
     * (readable as for AttachableBinariesQuery), or uploaded by them.
     *
     * @param binaryId the binary
     * @param itemTypeIds the item types whose binaries count
     * @param readable for each category, the perspectives it grants reading through; null for no restriction
     * @param uploadedBy the caller
     * @return whether they could
     */
    boolean mayAttach(UUID binaryId, Set<UUID> itemTypeIds, @org.springframework.lang.Nullable Map<UUID, Set<UUID>> readable, UUID uploadedBy);

    /**
     * How many binaries each item holds through the perspective.
     *
     * @param itemIds the items
     * @param perspectiveId the perspective
     * @return the counts, by item
     */
    Map<UUID, Integer> counts(Collection<UUID> itemIds, UUID perspectiveId);
}
