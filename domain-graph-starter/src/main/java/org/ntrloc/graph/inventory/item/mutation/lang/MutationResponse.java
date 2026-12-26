/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.List;
import java.util.UUID;

/**
 * transactionId is always populated, committed or not -- callers that used commit=false need it to confirm later;
 * callers that left commit at its default have no particular use for it today, but it costs nothing to return.
 *
 * @param items what was done to items
 * @param itemLinks what was done to item links
 * @param binaryLinks what was done to item–binary links
 * @param transactionId the transaction, committed or not
 */
public record MutationResponse(List<ItemMutationResult> items, List<ItemLinkMutationResult> itemLinks,
                               List<BinaryLinkMutationResult> binaryLinks, UUID transactionId) {
}
