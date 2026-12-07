package org.ntrloc.graph.db.partition.authorization.repository;

import org.ntrloc.graph.access.Pipeline;
import org.ntrloc.graph.access.PipelineLayout;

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
