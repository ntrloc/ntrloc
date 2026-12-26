/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.UUID;

/**
 * An item deleted.
 *
 * @param itemId the item
 */
public record ItemDeleteEntry(UUID itemId) implements LedgerEntry {
}
