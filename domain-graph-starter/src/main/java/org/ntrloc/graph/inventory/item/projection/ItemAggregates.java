/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.inventory.item.CategorySource;
import org.ntrloc.graph.inventory.item.projection.lang.AggregateSpec;
import org.ntrloc.graph.inventory.item.projection.lang.GroupedBinaryLinkCountSpec;
import org.ntrloc.graph.inventory.item.projection.lang.GroupedLinkCountSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkCountSpec;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * What a single-item projection asked to have worked out about its item (AggregateSpec), by the names it gave; each
 * type is answered by what reads that kind of link, so it counts what a projection of them would return.
 */
@Component
public class ItemAggregates {

    private final ItemProjectionEngine projectionEngine;
    private final ItemBinaries itemBinaries;

    /**
     * Creates it.
     *
     * @param projectionEngine counts links to items
     * @param itemBinaries counts binaries held
     */
    public ItemAggregates(ItemProjectionEngine projectionEngine, ItemBinaries itemBinaries) {
        this.projectionEngine = projectionEngine;
        this.itemBinaries = itemBinaries;
    }

    /**
     * The aggregates' values, by name.
     *
     * @param itemId the item
     * @param itemTypeId its type
     * @param aggregates what to work out, by name
     * @param grants the caller's grants
     * @param categories where items' categories come from
     * @return the values, by name
     */
    public Map<String, Object> of(UUID itemId, UUID itemTypeId, Map<String, AggregateSpec> aggregates, UserGrantsView grants,
                                  CategorySource categories) {
        Map<String, LinkCountSpec> counted = new LinkedHashMap<>();
        aggregates.forEach((name, aggregate) -> {
            if (aggregate instanceof LinkCountSpec count) counted.put(name, count);
        });
        Map<String, Long> counts = counted.isEmpty() ? Map.of() : projectionEngine.linkCounts(itemTypeId, itemId, counted, grants, categories);
        Map<String, Object> values = new LinkedHashMap<>();
        aggregates.forEach((name, aggregate) -> values.put(name, switch (aggregate) {
            case GroupedLinkCountSpec _ -> projectionEngine.linkCounts(itemId, grants, categories);
            case GroupedBinaryLinkCountSpec _ -> itemBinaries.counts(itemId, itemTypeId, grants, categories);
            case LinkCountSpec _ -> counts.get(name);
        }));
        return values;
    }
}
