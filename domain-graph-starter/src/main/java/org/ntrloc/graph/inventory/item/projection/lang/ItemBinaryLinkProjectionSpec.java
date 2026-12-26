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
 * What to project of the binaries an item holds through one binary link: which links (filter on the link's properties,
 * sorted, at most limit per item), which of the binaries' properties (as BinaryProjectionSpec#properties names them;
 * null for all), and which of their binary links, each with its own controls (none unless named).
 *
 * @param filter which links, on their properties
 * @param sortField a link property to sort on
 * @param sortDirection ASC or DESC
 * @param limit at most this many per item
 * @param properties the binaries' properties to return; null for all
 * @param links the binaries' binary links to follow; none unless named
 */
public record ItemBinaryLinkProjectionSpec(@Nullable Predicate filter, @Nullable String sortField, @Nullable String sortDirection,
                                           @Nullable Integer limit, @Nullable List<String> properties,
                                           @Nullable Map<String, BinaryBinaryLinkProjectionSpec> links) {

    /** Every link, its binary's known properties, and none of the binary's own links. */
    public static final ItemBinaryLinkProjectionSpec ALL = new ItemBinaryLinkProjectionSpec(null, null, null, null, null, null);
}
