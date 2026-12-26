/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelineStoreReader.PipelineOverride;
import org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStoreReader.PipelineRecord;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Pipelines as a changeset has them, one per item type: live's now, with its overrides applied. {@code changed}:
 * whether the changeset changes it. An override for an item type live no longer has is left out.
 *
 * @param byItemType the pipelines, by item type
 */
public record ChangesetPipelines(Map<UUID, Entry> byItemType) {

    /**
     * One item type's pipeline. pipelineId: live's.
     *
     * @param pipelineId live's pipeline
     * @param itemTypeId the item type
     * @param pipeline the pipeline
     * @param layout how it is drawn
     * @param changed whether the changeset changes it
     */
    public record Entry(UUID pipelineId, UUID itemTypeId, Pipeline pipeline, PipelineLayout layout, boolean changed) {}

    static ChangesetPipelines of(List<PipelineRecord> live, List<PipelineOverride> overrides) {
        Map<UUID, Entry> pipelines = new LinkedHashMap<>();
        live.forEach(p -> pipelines.put(p.itemTypeId(), new Entry(p.id(), p.itemTypeId(), p.pipeline(), p.layout(), false)));
        for (PipelineOverride o : overrides) {
            Entry l = pipelines.get(o.itemTypeId());
            if (l != null) pipelines.put(o.itemTypeId(), new Entry(l.pipelineId(), o.itemTypeId(), o.pipeline(), o.layout(), true));
        }
        return new ChangesetPipelines(Map.copyOf(pipelines));
    }

    /**
     * An item type's pipeline.
     *
     * @param itemTypeId the item type
     * @return the pipeline, or empty
     */
    public Optional<Entry> find(UUID itemTypeId) {
        return Optional.ofNullable(byItemType.get(itemTypeId));
    }

    /**
     * Every pipeline.
     *
     * @return the pipelines
     */
    public List<Pipeline> pipelines() {
        return byItemType.values().stream().map(Entry::pipeline).toList();
    }
}
