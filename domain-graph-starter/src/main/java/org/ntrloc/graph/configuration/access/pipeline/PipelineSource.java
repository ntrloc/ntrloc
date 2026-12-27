/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.Pipeline;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Where an item type's pipelines come from, by the facts they watch, so a change never reads a pipeline it can't
 * trigger.
 */
public interface PipelineSource {

    /**
     * The item type's pipeline, when it watches any of the facts that changed.
     *
     * @param itemTypeId the item type
     * @param changedFactIds the facts that changed
     * @return the pipeline, or empty
     */
    Optional<Pipeline> pipelineWatching(UUID itemTypeId, Set<UUID> changedFactIds);

    /**
     * The item type's pipeline, whatever it watches: for recalculating an existing item's categories on request.
     *
     * @param itemTypeId the item type
     * @return the pipeline, or empty
     */
    Optional<Pipeline> pipelineFor(UUID itemTypeId);

    /**
     * Every pipeline, of any item type, watching any of these facts (properties, states, link perspectives): those that
     * may read a change made to some other item, or to a link.
     *
     * @param factIds the facts
     * @return the pipelines
     */
    List<Pipeline> pipelinesWatchingAny(Set<UUID> factIds);
}
