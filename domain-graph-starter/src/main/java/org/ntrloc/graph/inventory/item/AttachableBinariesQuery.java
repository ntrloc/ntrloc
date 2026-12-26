/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The binaries a caller could attach, most recently attached or uploaded first: those held by items of these item
 * types, through any binary link, where readable isn't null only through a perspective it grants on one of the item's
 * categories (category id to the perspective ids it grants reading through); and the originals uploadedBy uploaded.
 * binaryTypeIds (null: any) narrows them to binaries of these types. A page of them: skipping {@code offset}, at most {@code limit}.
 *
 * @param itemTypeIds the item types whose binaries count
 * @param readable for each category, the perspectives it grants reading through; null for no restriction
 * @param uploadedBy the caller, whose own uploads count
 * @param binaryTypeIds the binary types to narrow to; null for any
 * @param offset how many to skip
 * @param limit how many to return
 */
public record AttachableBinariesQuery(Set<UUID> itemTypeIds, @Nullable Map<UUID, Set<UUID>> readable, UUID uploadedBy,
                                      @Nullable Set<UUID> binaryTypeIds, int offset, int limit) {

    /**
     * One binary, with an item and binary link holding it where the caller may see it (null: none, an upload of theirs).
     *
     * @param binaryId the binary
     * @param itemId an item holding it that the caller may see; null for an upload of theirs
     * @param linkId the binary link it's held through; null for an upload of theirs
     */
    public record Found(UUID binaryId, @Nullable UUID itemId, @Nullable UUID linkId) {}

    /**
     * The page, and whether there are older ones after it.
     *
     * @param binaries the binaries
     * @param more whether there are older ones
     */
    public record Page(List<Found> binaries, boolean more) {}
}
