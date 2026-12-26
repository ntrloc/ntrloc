/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.List;
import java.util.UUID;

/**
 * Replaces whatever carrier it receives with its own categories: a fresh start mid-pipeline.
 *
 * @param id its carrier address
 * @param gate when it fires
 * @param categoryIds the categories
 */
public record SetCategories(UUID id, Gate gate, List<UUID> categoryIds) implements CarrierBlock {

    /** Requires an id and at least one category; no gate means always. */
    public SetCategories {
        if (id == null) throw new IllegalArgumentException("SetCategories requires an id");
        gate = gate == null ? Gate.UNCONDITIONAL : gate;
        if (categoryIds == null || categoryIds.isEmpty()) {
            throw new IllegalArgumentException("SetCategories requires at least 1 category");
        }
        categoryIds = List.copyOf(categoryIds);
    }
}
