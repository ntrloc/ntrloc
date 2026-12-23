/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.UUID;

// userId (security_user.id) is a payload-level attribution field, distinct from ledger_entry's own
// created_by (Part E of docs/ntrloc-principal-enforcement-plan.md). In the only path that
// constructs this today (ManualCategoryAssignmentService), it will equal the entry's own created_by,
// since there's exactly one actor per call; kept per-category
// rather than only read off the entry so a category's attribution stays self-describing even if a
// future caller ever batches manual assignments from different actors into one transaction.
// reason is mandatory, unlike a rule (whose own definition is the explanation) -- a person acting
// directly has no other record of why.
public record ManuallyAppliedCategory(UUID categoryId, UUID userId, String reason) implements CategoryAttribution {
}
