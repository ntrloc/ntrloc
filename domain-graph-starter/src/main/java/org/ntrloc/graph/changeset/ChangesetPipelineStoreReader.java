package org.ntrloc.graph.changeset;

import org.ntrloc.graph.access.Pipeline;
import org.ntrloc.graph.access.PipelineLayout;

import java.util.List;
import java.util.UUID;

/** Reading a changeset's pipeline overrides (table changeset_pipeline). */
public interface ChangesetPipelineStoreReader {

    /** An item type's pipeline as the changeset has it, whole. basePosition as for categories. */
    record PipelineOverride(UUID itemTypeId, boolean enabled, Pipeline pipeline, PipelineLayout layout, long basePosition) {}

    List<PipelineOverride> pipelineOverrides(UUID changesetId);
}
