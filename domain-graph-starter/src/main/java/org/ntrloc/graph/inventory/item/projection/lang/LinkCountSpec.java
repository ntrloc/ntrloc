/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import org.ntrloc.graph.inventory.lang.Predicate;
import org.springframework.lang.Nullable;

import java.util.Map;

/**
 * How many links the item has, through the link of this name, that the caller may see and that pass the predicate
 * (whose subject is the link, as in a LINK filter); with none, every such link. Allowed in collection projections too,
 * where it can be sorted by (SortSpec.ByAggregate).
 *
 * @param link the link, by name, on the item's type
 * @param predicate what a link must pass to count; null for every link
 * @param unexpected anything else the request gave it, which is refused
 */
public record LinkCountSpec(String link, @Nullable Predicate predicate, @JsonAnySetter @Nullable Map<String, Object> unexpected) implements AggregateSpec {

    /** Refuses arguments it doesn't take. */
    public LinkCountSpec {
        if (unexpected != null && !unexpected.isEmpty()) {
            throw new IllegalArgumentException("LINK_COUNT takes link and predicate, not " + String.join(", ", unexpected.keySet()));
        }
    }

    /**
     * The aggregate.
     *
     * @param link the link, by name
     * @param predicate what a link must pass to count; null for every link
     */
    public LinkCountSpec(String link, @Nullable Predicate predicate) {
        this(link, predicate, null);
    }
}
