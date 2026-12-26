/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.List;
import java.util.UUID;

/**
 * Same shape as AddCategories, opposite operation (set difference instead of union). Commutative, same as AddCategories
 * -- safe in any order, from any starting carrier.
 *
 * @param id its carrier address
 * @param gate when it fires
 * @param categoryIds the categories
 */
public record RemoveCategories(UUID id, Gate gate, List<UUID> categoryIds) implements CarrierBlock {

    /** Requires an id and at least one category; no gate means always. */
    public RemoveCategories {
        if (id == null) throw new IllegalArgumentException("RemoveCategories requires an id");
        gate = gate == null ? Gate.UNCONDITIONAL : gate;
        if (categoryIds == null || categoryIds.isEmpty()) {
            throw new IllegalArgumentException("RemoveCategories requires at least 1 category");
        }
        categoryIds = List.copyOf(categoryIds);
    }
}
