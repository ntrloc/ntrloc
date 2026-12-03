package org.ntrloc.graph.changeset;

import org.ntrloc.graph.access.Pipeline;
import org.ntrloc.graph.access.PipelineLayout;
import org.ntrloc.graph.changeset.ChangesetPipelineStoreReader.PipelineOverride;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryDecisionPipelineStoreReader.PipelineRow;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Pipelines as a changeset has them, one per item type: live's now, with its overrides applied
 * (docs/ntrloc-changesets-plan.md Phase 3). {@code changed}: whether the changeset changes it. An override for an item
 * type live no longer has is left out.
 */
public record ChangesetPipelines(Map<UUID, Entry> byItemType) {

    /** One item type's pipeline. pipelineId: live's. */
    public record Entry(UUID pipelineId, UUID itemTypeId, boolean enabled, Pipeline pipeline, PipelineLayout layout, boolean changed) {}

    static ChangesetPipelines of(List<PipelineRow> live, List<PipelineOverride> overrides) {
        Map<UUID, Entry> pipelines = new LinkedHashMap<>();
        live.forEach(p -> pipelines.put(p.itemTypeId(), new Entry(p.id(), p.itemTypeId(), p.enabled(), p.pipeline(), p.layout(), false)));
        for (PipelineOverride o : overrides) {
            Entry l = pipelines.get(o.itemTypeId());
            if (l != null) pipelines.put(o.itemTypeId(), new Entry(l.pipelineId(), o.itemTypeId(), o.enabled(), o.pipeline(), o.layout(), true));
        }
        return new ChangesetPipelines(Map.copyOf(pipelines));
    }

    public Optional<Entry> find(UUID itemTypeId) {
        return Optional.ofNullable(byItemType.get(itemTypeId));
    }

    public List<Pipeline> pipelines() {
        return byItemType.values().stream().map(Entry::pipeline).toList();
    }
}
