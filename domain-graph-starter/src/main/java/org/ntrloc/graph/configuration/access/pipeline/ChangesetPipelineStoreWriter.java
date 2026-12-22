package org.ntrloc.graph.configuration.access.pipeline;

import java.util.UUID;

/** Writing a changeset's pipeline overrides: only ChangesetPipelineService. */
public interface ChangesetPipelineStoreWriter extends ChangesetPipelineStoreReader {

    void putPipeline(UUID changesetId, PipelineOverride override);

    void removePipeline(UUID changesetId, UUID itemTypeId);
}
