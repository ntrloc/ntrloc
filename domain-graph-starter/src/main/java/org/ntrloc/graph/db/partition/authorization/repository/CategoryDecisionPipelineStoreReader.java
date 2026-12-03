package org.ntrloc.graph.db.partition.authorization.repository;

import org.ntrloc.graph.access.Pipeline;
import org.ntrloc.graph.access.PipelineLayout;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Reading category decision pipelines, one per item type. See CategoryDecisionPipelineStore. */
public interface CategoryDecisionPipelineStoreReader {

    record PipelineRow(UUID id, UUID itemTypeId, boolean enabled, Pipeline pipeline, PipelineLayout layout) {}

    List<PipelineRow> getAllPipelines();

    Optional<PipelineRow> findById(UUID id);

    Optional<PipelineRow> findByItemTypeId(UUID itemTypeId);
}
