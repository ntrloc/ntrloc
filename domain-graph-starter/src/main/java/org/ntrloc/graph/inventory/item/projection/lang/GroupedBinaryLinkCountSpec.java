/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import org.springframework.lang.Nullable;

import java.util.Map;

/**
 * How many binaries the item holds that the caller may see, by binary link name; a binary link with none is left out.
 * Single-item projections only, at the root. It takes no arguments.
 *
 * @param unexpected anything else the request gave it, which is refused
 */
public record GroupedBinaryLinkCountSpec(@JsonAnySetter @Nullable Map<String, Object> unexpected) implements AggregateSpec {

    /** Refuses arguments. */
    public GroupedBinaryLinkCountSpec {
        if (unexpected != null && !unexpected.isEmpty()) {
            throw new IllegalArgumentException("GROUPED_BINARY_LINK_COUNT takes no arguments, not " + String.join(", ", unexpected.keySet()));
        }
    }

    /** The aggregate. */
    public GroupedBinaryLinkCountSpec() {
        this(null);
    }
}
