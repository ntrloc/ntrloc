/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.UUID;

/**
 * A category conferred or revoked by the item type's category decision pipeline. A later evaluation revokes only what
 * the pipeline applied: a category held manually is left alone.
 *
 * @param categoryId the category
 */
public record PipelineAppliedCategory(UUID categoryId) implements CategoryAttribution {
}
