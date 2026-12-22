package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.predicate.Pipeline;
import org.ntrloc.graph.configuration.access.lang.predicate.PipelineLayout;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Reading category decision pipelines, one per item type. See CategoryDecisionPipelineStore. */
public interface CategoryDecisionPipelineStoreReader {

    record PipelineRecord(UUID id, UUID itemTypeId, Pipeline pipeline, PipelineLayout layout) {}

    List<PipelineRecord> getAllPipelines();

    Optional<PipelineRecord> findById(UUID id);

    Optional<PipelineRecord> findByItemTypeId(UUID itemTypeId);
}
