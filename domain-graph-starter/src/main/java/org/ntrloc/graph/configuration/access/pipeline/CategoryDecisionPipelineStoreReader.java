/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;


import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Reading category decision pipelines, one per item type. See CategoryDecisionPipelineStore. */
public interface CategoryDecisionPipelineStoreReader {

    /**
     * A stored pipeline.
     *
     * @param id the pipeline
     * @param itemTypeId the item type
     * @param pipeline the pipeline
     * @param layout how it is drawn
     */
    record PipelineRecord(UUID id, UUID itemTypeId, Pipeline pipeline, PipelineLayout layout) {}

    /**
     * Every pipeline.
     *
     * @return the pipelines
     */
    List<PipelineRecord> getAllPipelines();

    /**
     * A pipeline.
     *
     * @param id the pipeline
     * @return the pipeline, or empty
     */
    Optional<PipelineRecord> findById(UUID id);

    /**
     * An item type's pipeline.
     *
     * @param itemTypeId the item type
     * @return the pipeline, or empty
     */
    Optional<PipelineRecord> findByItemTypeId(UUID itemTypeId);
}
