/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The items holding a binary (its item links, seen from the binary), a page of them: through these binary link
 * perspectives (null: any), of these item types, and where readable isn't null, only through a perspective it grants on one of the
 * item's categories (category id to the perspective ids it grants reading through).
 *
 * @param binaryId the binary
 * @param perspectiveIds the binary link perspectives; null for any
 * @param itemTypeIds the item types
 * @param readable for each category, the perspectives it grants reading through; null for no restriction
 * @param offset how many to skip
 * @param limit how many to return
 */
public record LinkedItemsQuery(UUID binaryId, @Nullable Set<UUID> perspectiveIds, Set<UUID> itemTypeIds,
                               @Nullable Map<UUID, Set<UUID>> readable, int offset, int limit) {

    /**
     * One item holding the binary, through which link and perspective.
     *
     * @param linkId the link
     * @param itemId the item
     * @param itemTypeId its type
     * @param perspectiveId the perspective
     */
    public record LinkedItem(UUID linkId, UUID itemId, UUID itemTypeId, UUID perspectiveId) {}

    /**
     * A page of the items holding a binary.
     *
     * @param items the items
     * @param total how many there are in all
     */
    public record Page(java.util.List<LinkedItem> items, long total) {}
}
