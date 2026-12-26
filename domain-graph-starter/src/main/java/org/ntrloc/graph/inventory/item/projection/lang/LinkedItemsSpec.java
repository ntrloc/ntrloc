/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * The items holding a binary: through the binary link named (null: any), of the item type named and its subtypes (null:
 * any), a page of them (offset, limit: default 50, at most 200).
 *
 * @param binaryId the binary
 * @param binaryLink the binary link, by name; null for any
 * @param itemTypeName the item type, by name; null for any
 * @param offset how many to skip
 * @param limit how many to return: 50 unless set, at most 200
 */
public record LinkedItemsSpec(UUID binaryId, @Nullable String binaryLink, @Nullable String itemTypeName, @Nullable Integer offset,
                              @Nullable Integer limit) {
}
