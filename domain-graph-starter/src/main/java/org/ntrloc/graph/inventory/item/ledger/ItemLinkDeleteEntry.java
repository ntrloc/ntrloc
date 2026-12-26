/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.UUID;

/**
 * A link deleted.
 *
 * @param linkId the link
 */
public record ItemLinkDeleteEntry(UUID linkId) implements LedgerEntry {
}
