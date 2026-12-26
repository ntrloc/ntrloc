/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.schema.SchemaChangeEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Gives every new item type a pipeline that does nothing (Start straight to End), so there's always one to open. */
@Component
public class DefaultPipelineInitializer {

    private final PipelineService pipelineService;

    /**
     * Creates the initializer.
     *
     * @param pipelineService writes pipelines to live
     */
    public DefaultPipelineInitializer(PipelineService pipelineService) {
        this.pipelineService = pipelineService;
    }

    /**
     * Gives a new item type its default pipeline.
     *
     * @param event the event
     */
    @EventListener
    public void onItemTypeCreated(SchemaChangeEvent.ItemTypeCreated event) {
        pipelineService.createDefault(event.itemTypeId());
    }
}
