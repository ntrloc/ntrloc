/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.UUID;

/**
 * A category conferred or revoked by a category decision pipeline. pipelineId lets a later evaluation of the same
 * pipeline revoke only what it applied: a category held manually, or by another pipeline, is left alone.
 *
 * @param categoryId the category
 * @param pipelineId the pipeline
 */
public record PipelineAppliedCategory(UUID categoryId, UUID pipelineId) implements CategoryAttribution {
}
