/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.UUID;

/**
 * A category applied by a person, with why: unlike a rule, a person leaves no other record of the reason.
 *
 * @param categoryId the category
 * @param userId who applied it
 * @param reason why
 */
public record ManuallyAppliedCategory(UUID categoryId, UUID userId, String reason) implements CategoryAttribution {
}
