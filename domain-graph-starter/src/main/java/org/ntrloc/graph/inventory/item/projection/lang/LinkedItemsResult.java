/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import java.util.List;
import java.util.UUID;

/**
 * The items holding a binary that the caller may see holding it, a page of them, and how many there are in all.
 *
 * @param items the page of items
 * @param totalCount how many there are in all
 */
public record LinkedItemsResult(List<LinkedItem> items, long totalCount) {

    /**
     * An item holding the binary: which item, and through which of its binary links.
     *
     * @param itemId the item
     * @param itemType its type, by name
     * @param displayLabel its display label
     * @param binaryLink the binary link it holds the binary through
     * @param linkId the link
     */
    public record LinkedItem(UUID itemId, String itemType, String displayLabel, String binaryLink, UUID linkId) {}
}
