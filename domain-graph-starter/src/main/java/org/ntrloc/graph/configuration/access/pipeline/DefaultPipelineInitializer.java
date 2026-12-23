/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.schema.SchemaChangeEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

// Every item type gets a category decision pipeline the moment it exists -- a no-op shape (Start routed
// straight to End, nothing else) rather than no pipeline at all, so "what decides this type's access
// categories" always has an answer an admin can open and build on, instead of a missing-pipeline special
// case every reader would otherwise need to handle. Mirrors DefaultUserGroupInitializer's own
// onItemTypeCreated -- same event, same synchronous @EventListener -- but a separate concern from it
// (pipeline existence, not type-visibility grants).
@Component
public class DefaultPipelineInitializer {

    private final PipelineService pipelineService;

    public DefaultPipelineInitializer(PipelineService pipelineService) {
        this.pipelineService = pipelineService;
    }

    @EventListener
    public void onItemTypeCreated(SchemaChangeEvent.ItemTypeCreated event) {
        pipelineService.createDefault(event.itemTypeId());
    }
}
