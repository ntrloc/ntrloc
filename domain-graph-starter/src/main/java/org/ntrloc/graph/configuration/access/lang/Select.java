/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.List;
import java.util.UUID;

// A real carrier block, not a virtual/sugar one -- it has a genuine carrier input and output of its
// own, pushed into like every other carrier block. Routes one shared carrier input to several
// independently-consequential branches (adds), each an ordinary AddCategories with its own ordinary gate
// -- nothing special about how a row fires, it's the exact same mechanism any standalone AddCategories
// already has. Each row's AddCategories.id() doubles as that row's own carrier output pin, addressable by
// Route the same way any other carrier block's id is (see Pipeline/PipelineEvaluator) -- something
// downstream can wire to NATURE's own output specifically, not just Select's primary one.
//
// `gate` is the block's "if", as on every other carrier block: while it doesn't hold, the Select isn't
// evaluated, so no row adds anything. id() is this block's own primary pin, both carrier-in and the
// carrier-out every CarrierBlock has, and it is (Otherwise): it passes carrierIn on exactly when no row
// matched (including when the Select wasn't evaluated), and is empty otherwise. Otherwise has no gate
// of its own.
//
// Every row is fed the same carrier Select itself received -- a broadcast, not something an admin
// wires with an explicit Route (see PipelineEvaluator): nothing ever routes to a row from outside.
//
// separateOutputs (absent: true): each row has its own output, as above. Without, the Select has one
// output only, id(): the carrier with every matched row's categories added (unchanged when none matched,
// or the Select wasn't evaluated), and its rows can't be routed from.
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
