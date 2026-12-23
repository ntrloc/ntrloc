/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * The items holding a binary (its item links, docs/ntrloc-binary-space-plan.md §5.3): through the binary link named (null:
 * any), of the item type named and its subtypes (null: any), a page of them (offset, limit: default 50, at most 200).
 */
public record LinkedItemsSpec(UUID binaryId, @Nullable String binaryLink, @Nullable String itemTypeName, @Nullable Integer offset,
                              @Nullable Integer limit) {
}
