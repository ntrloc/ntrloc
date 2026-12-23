/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import java.util.List;
import java.util.UUID;

/** The items holding a binary that the caller may see holding it, a page of them, and how many there are in all. */
public record LinkedItemsResult(List<LinkedItem> items, long totalCount) {

    /** An item holding the binary: which item, and through which of its binary links. */
    public record LinkedItem(UUID itemId, String itemType, String displayLabel, String binaryLink, UUID linkId) {}
}
