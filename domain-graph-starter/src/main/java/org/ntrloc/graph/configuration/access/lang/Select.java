/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.List;
import java.util.UUID;

/**
 * Broadcasts its carrier to several rows, each an AddCategories with its own gate and, by default, its own output.
 * While its gate doesn't hold, nothing is added. Its own output (Otherwise) passes the carrier on when no row matched.
 * separateOutputs false: one output, with every matched row's categories added.
 */
public record Select(UUID id, Gate gate, List<AddCategories> adds, Boolean separateOutputs) implements CarrierBlock {

    public Select {
        if (id == null) throw new IllegalArgumentException("Select requires an id");
        gate = gate == null ? Gate.UNCONDITIONAL : gate;
        if (adds == null || adds.isEmpty()) {
            throw new IllegalArgumentException("Select requires at least 1 add");
        }
        adds = List.copyOf(adds);
        separateOutputs = separateOutputs == null || separateOutputs;
    }

    public Select(UUID id, Gate gate, List<AddCategories> adds) {
        this(id, gate, adds, true);
    }
}
