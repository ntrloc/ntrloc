/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.Pipeline;
import java.util.List;
import java.util.Set;
import java.util.UUID;

// Where category decision pipelines bound to a given item type come from. Deliberately separate from
// Pipeline itself, which carries no item-type binding of its own -- the binding lives wherever a
// pipeline is stored, not in the pipeline graph.
//
// Scoped by watched facts, not just item type: a pipeline bound to an item type that doesn't watch
// anything in changedFactIds has no reason to run (see WatchDerivation) -- pushing that filter into
// the source itself (a single indexed lookup against each pipeline's precomputed watch set, for the
// one real implementation, CategoryDecisionPipelineStore) means a mutation never pays to walk,
// deserialize, or evaluate a pipeline it was never going to fire.
public interface PipelineSource {

    List<Pipeline> pipelinesWatching(UUID itemTypeId, Set<UUID> changedFactIds);

    // Every pipeline bound to the item type, whatever it watches: for recalculating an existing
    // item's categories on request.
    List<Pipeline> pipelinesFor(UUID itemTypeId);

    // Every pipeline, of any item type, watching any of these facts (properties, states, link perspectives): those
    // that may read a change made to some other item, or to a link.
    List<Pipeline> pipelinesWatchingAny(Set<UUID> factIds);
}
