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

/** Reading item–binary links as committed (docs/ntrloc-binary-space-plan.md §5.3). See BinaryLinkRegister. */
public interface BinaryLinkRegisterReader {

    Optional<BinaryLinkRegisterRecord> find(UUID linkId);

    /** The item's binary links, oldest first. */
    List<BinaryLinkRegisterRecord> ofItem(UUID itemId);

    /** The links the query asks for, each item's in the query's order. */
    List<BinaryLinkRegisterRecord> follow(BinaryLinkQuery query);

    /** The items holding a binary, as the query asks, oldest link first, with how many there are in all. */
    LinkedItemsQuery.Page linkedItems(LinkedItemsQuery query);

    /** A page of the binaries the query lets a caller attach, most recently attached or uploaded first. */
    AttachableBinariesQuery.Page attachable(AttachableBinariesQuery query);

    /**
     * Whether the caller could attach this binary: held by an item of these types through a binary link they may read
     * (readable as for AttachableBinariesQuery), or uploaded by them.
     */
    boolean mayAttach(UUID binaryId, Set<UUID> itemTypeIds, @org.springframework.lang.Nullable Map<UUID, Set<UUID>> readable, UUID uploadedBy);

    /** How many binaries each item holds through the perspective. */
    Map<UUID, Integer> counts(Collection<UUID> itemIds, UUID perspectiveId);
}
