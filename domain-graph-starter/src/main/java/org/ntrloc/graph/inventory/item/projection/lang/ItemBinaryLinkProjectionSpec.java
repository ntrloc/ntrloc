/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.ntrloc.graph.inventory.lang.Predicate;
import org.ntrloc.graph.inventory.binary.projection.BinaryBinaryLinkProjectionSpec;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * What to project of the binaries an item holds through one binary link (docs/ntrloc-binary-space-plan.md §5.3): which
 * links (filter on the link's properties, sorted, at most limit per item), which of the binaries' properties (as
 * BinaryProjectionSpec#properties names them; null for all), and which of their binary links, each with its own controls
 * (none unless named).
 */
public record ItemBinaryLinkProjectionSpec(@Nullable Predicate filter, @Nullable String sortField, @Nullable String sortDirection,
                                           @Nullable Integer limit, @Nullable List<String> properties,
                                           @Nullable Map<String, BinaryBinaryLinkProjectionSpec> links) {

    /** Every link, its binary's known properties, and none of the binary's own links. */
    public static final ItemBinaryLinkProjectionSpec ALL = new ItemBinaryLinkProjectionSpec(null, null, null, null, null, null);
}
