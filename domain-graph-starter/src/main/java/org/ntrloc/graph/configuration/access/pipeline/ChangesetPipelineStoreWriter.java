/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import java.util.UUID;

/** Writing a changeset's pipeline overrides: only ChangesetPipelineService. */
public interface ChangesetPipelineStoreWriter extends ChangesetPipelineStoreReader {

    /**
     * Stores a changeset's override of an item type's pipeline, replacing any before it.
     *
     * @param changesetId the changeset
     * @param override the override
     */
    void putPipeline(UUID changesetId, PipelineOverride override);

    /**
     * Removes a changeset's override of an item type's pipeline.
     *
     * @param changesetId the changeset
     * @param itemTypeId the item type
     */
    void removePipeline(UUID changesetId, UUID itemTypeId);
}
