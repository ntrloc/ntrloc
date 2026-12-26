/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A LedgerEntry plus the row metadata readItemStream/readLinkStream themselves discard.
 *
 * @param entry the entry
 * @param createdDate when it was made
 * @param createdBy who made it
 */
public record LedgerEntryRecord(LedgerEntry entry, OffsetDateTime createdDate, UUID createdBy) {
}
