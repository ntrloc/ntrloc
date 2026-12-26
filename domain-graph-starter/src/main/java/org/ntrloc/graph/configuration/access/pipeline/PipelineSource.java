/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.Pipeline;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Where an item type's pipelines come from, by the facts they watch, so a change never reads a pipeline it can't
 * trigger.
 */
public interface PipelineSource {

    List<Pipeline> pipelinesWatching(UUID itemTypeId, Set<UUID> changedFactIds);

    /**
     * Every pipeline bound to the item type, whatever it watches: for recalculating an existing item's categories on
     * request.
     */
    List<Pipeline> pipelinesFor(UUID itemTypeId);

    /**
     * Every pipeline, of any item type, watching any of these facts (properties, states, link perspectives): those that
     * may read a change made to some other item, or to a link.
     */
    List<Pipeline> pipelinesWatchingAny(Set<UUID> factIds);
}
