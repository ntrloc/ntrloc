package org.ntrloc.graph.db.partition.authorization.repository;

import org.ntrloc.graph.access.Pipeline;
import org.ntrloc.graph.access.PipelineLayout;

import java.util.Optional;
import java.util.UUID;

/** Writing category decision pipelines: only PipelineService (and test set-up). See CategoryDecisionPipelineStore. */
public interface CategoryDecisionPipelineStoreWriter extends CategoryDecisionPipelineStoreReader {

    PipelineRow createPipeline(UUID itemTypeId, Pipeline pipeline, PipelineLayout layout);

    /** Empty when there's no such pipeline. */
    Optional<PipelineRow> updatePipeline(UUID id, Pipeline pipeline, boolean enabled, PipelineLayout layout);

    void deletePipeline(UUID id);
}
