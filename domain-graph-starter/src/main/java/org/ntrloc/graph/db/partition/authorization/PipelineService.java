package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.access.End;
import org.ntrloc.graph.access.Pipeline;
import org.ntrloc.graph.access.PipelineLayout;
import org.ntrloc.graph.access.Route;
import org.ntrloc.graph.access.Start;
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
 * entry (pipeline:<item type>), which open changesets reconcile against. Its rules are shared with changesets.
 */
@Service
public class PipelineService {

    private final CategoryDecisionPipelineStoreWriter store;
    private final ChangeLog changeLog;

    public PipelineService(CategoryDecisionPipelineStoreWriter store, ChangeLog changeLog) {
        this.store = store;
        this.changeLog = changeLog;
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

    /** Saves the item type's pipeline whole. Empty when the type has none (it's gone). */
    @Transactional
    public Optional<PipelineRow> save(UUID itemTypeId, Pipeline pipeline, boolean enabled, PipelineLayout layout) {
        requireOutputsLead(pipeline);
        Optional<PipelineRow> live = store.findByItemTypeId(itemTypeId);
        if (live.isEmpty()) return Optional.empty();
        Optional<PipelineRow> saved = store.updatePipeline(live.get().id(), pipeline, enabled, layout);
        saved.ifPresent(_ -> changeLog.append("pipeline.updated", key(itemTypeId), List.of(itemTypeId), Map.of("enabled", live.get().enabled()),
                Map.of("enabled", enabled)));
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
