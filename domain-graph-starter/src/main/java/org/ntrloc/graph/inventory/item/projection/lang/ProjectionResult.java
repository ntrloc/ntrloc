/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * What a collection projection found.
 *
 * @param items              the page of items
 * @param totalCount         how many items match the filter
 * @param facetedCount       how many of those also match every facet selection
 * @param facets             value counts, by facet
 * @param stateMachineFacets item counts per current state, by state machine name; kept apart from facets
 */
public record ProjectionResult(
        List<ProjectedItem> items,
        long totalCount,
        long facetedCount,
        Map<String, List<FacetBucket>> facets,
        @Nullable Map<String, List<FacetBucket>> stateMachineFacets
) {
    /**
     * A result with no facets.
     *
     * @param items      the page of items
     * @param totalCount how many items match
     */
    public ProjectionResult(List<ProjectedItem> items, long totalCount) {
        this(items, totalCount, totalCount, null, null);
    }
}
