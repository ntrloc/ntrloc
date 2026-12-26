/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;


import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import java.util.List;
import java.util.UUID;

/** Reading a changeset's pipeline overrides (table changeset_pipeline). */
public interface ChangesetPipelineStoreReader {

    /**
     * An item type's pipeline as the changeset has it, whole. basePosition as for categories.
     *
     * @param itemTypeId the item type
     * @param pipeline the pipeline
     * @param layout how it is drawn
     * @param basePosition the live changelog position it's based on
     */
    record PipelineOverride(UUID itemTypeId, Pipeline pipeline, PipelineLayout layout, long basePosition) {}

    /**
     * A changeset's pipeline overrides.
     *
     * @param changesetId the changeset
     * @return the overrides
     */
    List<PipelineOverride> pipelineOverrides(UUID changesetId);
}
