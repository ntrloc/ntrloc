/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;


import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import java.util.Optional;
import java.util.UUID;

/** Writing category decision pipelines: only PipelineService (and test set-up). See CategoryDecisionPipelineStore. */
public interface CategoryDecisionPipelineStoreWriter extends CategoryDecisionPipelineStoreReader {

    /**
     * Stores an item type's pipeline.
     *
     * @param itemTypeId the item type
     * @param pipeline the pipeline
     * @param layout how it is drawn
     * @return the pipeline
     */
    PipelineRecord createPipeline(UUID itemTypeId, Pipeline pipeline, PipelineLayout layout);

    /**
     * Empty when there's no such pipeline.
     *
     * @param id the pipeline
     * @param pipeline the pipeline
     * @param layout how it is drawn
     * @return the pipeline, or empty
     */
    Optional<PipelineRecord> updatePipeline(UUID id, Pipeline pipeline, PipelineLayout layout);

    /**
     * Deletes a pipeline.
     *
     * @param id the pipeline
     */
    void deletePipeline(UUID id);
}
