/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.End;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.access.lang.Start;
import org.ntrloc.graph.configuration.access.category.CategoryRecalculations;
import org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStoreReader.PipelineRecord;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.SchemaApplyingEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Category decision pipelines in live, one per item type: the only writer of CategoryDecisionPipelineStore. A pipeline
 * changes in live only by applying a changeset; each change is one changelog entry ({@code pipeline:<item type>}), which open
 * changesets reconcile against. Its rules are shared with changesets. A change to what the pipeline decides starts
 * recalculating the type's existing items.
 */
@Service
public class PipelineService {

    private final CategoryDecisionPipelineStoreWriter store;
    private final ChangeLog changeLog;
    private final CategoryRecalculations recalculations;
    private final ObjectMapper objectMapper;
    private final SchemaService schemaService;

    /**
     * Creates the service.
     *
     * @param store stores the pipelines
     * @param changeLog the live changelog
     * @param recalculations recalculates existing items
     * @param objectMapper writes and reads the pipelines as JSON
     * @param schemaService reads the schema
     */
    public PipelineService(CategoryDecisionPipelineStoreWriter store, ChangeLog changeLog, CategoryRecalculations recalculations,
                           ObjectMapper objectMapper, SchemaService schemaService) {
        this.store = store;
        this.changeLog = changeLog;
        this.recalculations = recalculations;
        this.objectMapper = objectMapper;
        this.schemaService = schemaService;
    }

    /**
     * A schema change is refused while it removes a property a pipeline reads: the admin changes the pipelines first.
     *
     * @param event the event
     */
    @EventListener
    public void onSchemaApplying(SchemaApplyingEvent event) {
        Map<UUID, AdminPropertyDefinitionView> removed = event.removedProperties();
        if (removed.isEmpty()) return;
        Map<UUID, String> typeNames = event.before().items().stream()
                .collect(Collectors.toMap(AdminItemDefinitionView::id, AdminItemDefinitionView::name));
        List<String> readers = new ArrayList<>();
        for (PipelineRecord row : store.getAllPipelines()) {
            List<String> read = objectMapper.valueToTree(row.pipeline()).findValues("propertyId").stream()
                    .map(JsonNode::asString).distinct()
                    .map(id -> removed.get(UUID.fromString(id))).filter(Objects::nonNull)
                    .map(p -> "'" + p.name() + "'").sorted().toList();
            if (!read.isEmpty()) readers.add(typeNames.getOrDefault(row.itemTypeId(), "an item type") + "'s pipeline reads " + String.join(", ", read));
        }
        if (!readers.isEmpty()) {
            event.refuse("Category pipelines still read what this change removes; change them first: " + String.join("; ", readers.stream().sorted().toList()) + ".");
        }
    }

    /**
     * The changelog element key of an item type's pipeline.
     *
     * @param itemTypeId the item type
     * @return the key
     */
    public static String key(UUID itemTypeId) {
        return "pipeline:" + itemTypeId;
    }

    /**
     * The pipeline a new item type starts with: Start, then adding the given categories (when there are any), then End.
     *
     * @param itemTypeId the item type
     * @param categoryIds the categories every item gets; empty for a pipeline that decides nothing
     * @return the pipeline
     */
    @Transactional
    public PipelineRecord createDefault(UUID itemTypeId, List<UUID> categoryIds) {
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline;
        if (categoryIds.isEmpty()) {
            pipeline = new Pipeline(List.of(), List.of(), start, end, List.of(new Route(start.id(), List.of(end.id()))));
        } else {
            AddCategories add = new AddCategories(UUID.randomUUID(), null, categoryIds);
            pipeline = new Pipeline(List.of(), List.of(add), start, end,
                    List.of(new Route(start.id(), List.of(add.id())), new Route(add.id(), List.of(end.id()))));
        }
        PipelineRecord created = store.createPipeline(itemTypeId, pipeline, new PipelineLayout(null, null));
        changeLog.append("pipeline.created", key(itemTypeId), List.of(itemTypeId), null, Map.of());
        return created;
    }

    /**
     * Saves the item type's pipeline whole, by {@code requestedBy}. Empty when the type has none (it's gone). When it then
     * decides differently, the type's existing items are recalculated.
     *
     * @param itemTypeId the item type
     * @param pipeline the pipeline
     * @param layout how it is drawn
     * @param requestedBy who saved it
     * @return the pipeline, or empty
     */
    @Transactional
    public Optional<PipelineRecord> save(UUID itemTypeId, Pipeline pipeline, PipelineLayout layout, UUID requestedBy) {
        requireOutputsLead(pipeline);
        requireKnownProperties(pipeline);
        Optional<PipelineRecord> live = store.findByItemTypeId(itemTypeId);
        if (live.isEmpty()) return Optional.empty();
        Optional<PipelineRecord> saved = store.updatePipeline(live.get().id(), pipeline, layout);
        saved.ifPresent(_ -> {
            changeLog.append("pipeline.updated", key(itemTypeId), List.of(itemTypeId), Map.of(), Map.of());
            if (!live.get().pipeline().equals(pipeline)) recalculations.start(itemTypeId, requestedBy);
        });
        return saved;
    }

    /**
     * Refuses (IllegalArgumentException) a pipeline with an output leading nowhere: what leaves it would never apply.
     *
     * @param pipeline the pipeline
     */
    public static void requireOutputsLead(Pipeline pipeline) {
        List<String> loose = pipeline.outputsLeadingNowhere();
        if (!loose.isEmpty()) {
            throw new IllegalArgumentException("Every output must lead somewhere; these don't: " + String.join(", ", loose));
        }
    }

    /**
     * Refuses (IllegalArgumentException) a pipeline reading a property the schema doesn't have: one removed, or never
     * made.
     *
     * @param pipeline the pipeline
     */
    public void requireKnownProperties(Pipeline pipeline) {
        Set<UUID> known = schemaService.getAdminSchema().allProperties().keySet();
        boolean unknown = objectMapper.valueToTree(pipeline).findValues("propertyId").stream().map(JsonNode::asString).distinct()
                .anyMatch(id -> !known.contains(UUID.fromString(id)));
        if (unknown) throw new IllegalArgumentException("The pipeline reads a property that doesn't exist");
    }

    /**
     * Refuses (IllegalArgumentException) a pipeline naming a category not among these (one deleted, or never made).
     *
     * @param pipeline the pipeline
     * @param categoryIds the categories there are
     */
    public static void requireKnownCategories(Pipeline pipeline, Collection<UUID> categoryIds) {
        if (!categoryIds.containsAll(pipeline.categoryIds())) {
            throw new IllegalArgumentException("The pipeline names a category that doesn't exist");
        }
    }
}
