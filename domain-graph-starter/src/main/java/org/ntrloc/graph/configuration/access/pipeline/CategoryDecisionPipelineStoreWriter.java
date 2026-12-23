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

    PipelineRecord createPipeline(UUID itemTypeId, Pipeline pipeline, PipelineLayout layout);

    /** Empty when there's no such pipeline. */
    Optional<PipelineRecord> updatePipeline(UUID id, Pipeline pipeline, PipelineLayout layout);

    void deletePipeline(UUID id);
}
