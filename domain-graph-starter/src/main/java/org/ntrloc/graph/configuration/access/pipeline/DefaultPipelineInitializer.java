/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;
import org.ntrloc.graph.configuration.schema.SchemaChangeEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Gives every new item type a pipeline, so there's always one to open. A concrete type also gets a category of its own,
 * "Default &lt;type name&gt;", which its pipeline adds to every item; an abstract type has no items, so its pipeline goes
 * from Start straight to End. Category names are unique, so a taken name gets a number: "Default Cover (2)".
 */
@Component
public class DefaultPipelineInitializer {

    private final PipelineService pipelineService;
    private final AccessService accessService;
    private final CategoryStoreReader categories;

    /**
     * Creates the initializer.
     *
     * @param pipelineService writes pipelines to live
     * @param accessService writes categories to live
     * @param categories reads the category names in use
     */
    public DefaultPipelineInitializer(PipelineService pipelineService, AccessService accessService, CategoryStoreReader categories) {
        this.pipelineService = pipelineService;
        this.accessService = accessService;
        this.categories = categories;
    }

    /**
     * Gives a new item type its default pipeline, and a concrete one its default category.
     *
     * @param event the event
     */
    @EventListener
    public void onItemTypeCreated(SchemaChangeEvent.ItemTypeCreated event) {
        if (event.abstractType()) {
            pipelineService.createDefault(event.itemTypeId(), List.of());
            return;
        }
        CategoryRecord category = accessService.createCategory(freeName("Default " + event.name()), null, "ITEM_TYPE", event.itemTypeId());
        pipelineService.createDefault(event.itemTypeId(), List.of(category.id()));
    }

    private String freeName(String name) {
        Set<String> taken = categories.getAllCategories().stream().map(CategoryRecord::name).collect(Collectors.toSet());
        String candidate = name;
        for (int n = 2; taken.contains(candidate); n++) candidate = name + " (" + n + ")";
        return candidate;
    }
}
