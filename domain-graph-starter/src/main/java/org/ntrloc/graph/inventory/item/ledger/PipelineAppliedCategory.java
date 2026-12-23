/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.UUID;

// A category conferred (or revoked) by a category decision pipeline's evaluation. pipelineId scopes
// the provenance so that a later re-evaluation of the SAME pipeline can tell "is this category
// currently applied because of me" and safely revoke it when its own carrier blocks no longer
// want it -- a category held manually, or by a different pipeline, is left alone.
public record PipelineAppliedCategory(UUID categoryId, UUID pipelineId) implements CategoryAttribution {
}
