package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.access.End;
import org.ntrloc.graph.access.Pipeline;
import org.ntrloc.graph.access.PipelineLayout;
import org.ntrloc.graph.access.Route;
import org.ntrloc.graph.access.Start;
import org.ntrloc.graph.background.CategoryRecalculations;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryDecisionPipelineStoreReader.PipelineRow;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryDecisionPipelineStoreWriter;
import org.ntrloc.graph.db.partition.changelog.ChangeLog;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Category decision pipelines in live, one per item type: the only writer of CategoryDecisionPipelineStore. A pipeline
 * changes in live only by applying a changeset (docs/ntrloc-changesets-plan.md Phase 3); each change is one changelog
 * entry (pipeline:<item type>), which open changesets reconcile against. Its rules are shared with changesets. A change
 * to what the pipeline decides starts recalculating the type's existing items (docs/ntrloc-changesets-plan.md step 5.6).
 */
@Service
public class PipelineService {

    private final CategoryDecisionPipelineStoreWriter store;
    private final ChangeLog changeLog;
    private final CategoryRecalculations recalculations;

    public PipelineService(CategoryDecisionPipelineStoreWriter store, ChangeLog changeLog, CategoryRecalculations recalculations) {
        this.store = store;
        this.changeLog = changeLog;
        this.recalculations = recalculations;
    }

    public static String key(UUID itemTypeId) {
        return "pipeline:" + itemTypeId;
    }

    /** The pipeline a new item type starts with: Start routed straight to End, deciding nothing. */
    @Transactional
    public PipelineRow createDefault(UUID itemTypeId) {
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(), List.of(), start, end, List.of(new Route(start.id(), List.of(end.id()))));
        PipelineRow created = store.createPipeline(itemTypeId, pipeline, new PipelineLayout(null, null));
        changeLog.append("pipeline.created", key(itemTypeId), List.of(itemTypeId), null, Map.of());
        return created;
    }

    /**
     * Saves the item type's pipeline whole, by `requestedBy`. Empty when the type has none (it's gone). When it then
     * decides differently, the type's existing items are recalculated.
     */
    @Transactional
    public Optional<PipelineRow> save(UUID itemTypeId, Pipeline pipeline, PipelineLayout layout, UUID requestedBy) {
        requireOutputsLead(pipeline);
        Optional<PipelineRow> live = store.findByItemTypeId(itemTypeId);
        if (live.isEmpty()) return Optional.empty();
        Optional<PipelineRow> saved = store.updatePipeline(live.get().id(), pipeline, layout);
        saved.ifPresent(_ -> {
            changeLog.append("pipeline.updated", key(itemTypeId), List.of(itemTypeId), Map.of(), Map.of());
            if (!live.get().pipeline().equals(pipeline)) recalculations.start(itemTypeId, requestedBy);
        });
        return saved;
    }

    /** Refuses (IllegalArgumentException) a pipeline with an output leading nowhere: what leaves it would never apply. */
    public static void requireOutputsLead(Pipeline pipeline) {
        List<String> loose = pipeline.outputsLeadingNowhere();
        if (!loose.isEmpty()) {
            throw new IllegalArgumentException("Every output must lead somewhere; these don't: " + String.join(", ", loose));
        }
    }

    /** Refuses (IllegalArgumentException) a pipeline naming a category not among these (one deleted, or never made). */
    public static void requireKnownCategories(Pipeline pipeline, Collection<UUID> categoryIds) {
        if (!categoryIds.containsAll(pipeline.categoryIds())) {
            throw new IllegalArgumentException("The pipeline names a category that doesn't exist");
        }
    }
}
