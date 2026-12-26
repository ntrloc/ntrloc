/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.UUID;

/**
 * An item–binary link removed: the item no longer holds the binary through it. The binary itself stays.
 *
 * @param linkId the link
 */
public record BinaryLinkDeleteEntry(UUID linkId) implements LedgerEntry {
}
