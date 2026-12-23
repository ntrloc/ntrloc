/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.List;
import java.util.UUID;

// Same shape as AddCategories/RemoveCategories, but discards whatever carrier it receives entirely and
// replaces it outright -- simultaneously a sink for its predecessor's carrier and a fresh source for
// whatever follows, functionally a second implicit Start sitting mid-pipeline. Its carrier-in is
// still mandatory for structural completeness (no dangling paths) even though the value received
// never affects the output. No fork/join restriction: that concern assumed a procedural
// execution-order model this architecture never had -- SetCategories only ever looks at its own single,
// always-well-defined incoming pin, regardless of what any other branch is doing. See "Category
// actions" in the design notes for the full reasoning.
public record SetCategories(UUID id, Gate gate, List<UUID> categoryIds) implements CarrierBlock {

    public SetCategories {
        if (id == null) throw new IllegalArgumentException("SetCategories requires an id");
        gate = gate == null ? Gate.UNCONDITIONAL : gate;
        if (categoryIds == null || categoryIds.isEmpty()) {
            throw new IllegalArgumentException("SetCategories requires at least 1 category");
        }
        categoryIds = List.copyOf(categoryIds);
    }
}
