/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.List;
import java.util.UUID;

/**
 * Adds one or more categories to the carrier (set union). gate.isUnconditional() means this always fires. Minimum 1
 * category, not 2 like TotalityPredicate/ConditionGroup: adding a single category is already a complete, meaningful
 * operation, not a trivial case of "combining" something.
 *
 * @param id its carrier address
 * @param gate when it fires
 * @param categoryIds the categories
 */
public record AddCategories(UUID id, Gate gate, List<UUID> categoryIds) implements CarrierBlock {

    /** Requires an id and at least one category; no gate means always. */
    public AddCategories {
        if (id == null) throw new IllegalArgumentException("AddCategories requires an id");
        gate = gate == null ? Gate.UNCONDITIONAL : gate;
        if (categoryIds == null || categoryIds.isEmpty()) {
            throw new IllegalArgumentException("AddCategories requires at least 1 category");
        }
        categoryIds = List.copyOf(categoryIds);
    }
}
