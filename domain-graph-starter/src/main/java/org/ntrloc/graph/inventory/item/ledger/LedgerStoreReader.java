/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.List;
import java.util.UUID;

/** Reading the ledger. Anything may read it; it's hidden from projections, which read the register. */
public interface LedgerStoreReader {

    /**
     * An item's committed entries, oldest first.
     *
     * @param itemId the item
     * @return the entries
     */
    List<LedgerEntry> readItemStream(UUID itemId);

    /**
     * readItemStream for many items at once (items with no entries left out).
     *
     * @param itemIds the items
     * @return their entries, by item
     */
    java.util.Map<UUID, List<LedgerEntry>> readItemStreams(java.util.Collection<UUID> itemIds);

    /**
     * A link's committed entries, oldest first.
     *
     * @param linkId the link
     * @return the entries
     */
    List<LedgerEntry> readLinkStream(UUID linkId);

    /**
     * Same committed item stream as readItemStream, but with the per-row metadata (createdDate/createdBy)
     * readItemStream itself discards -- needed for per-property edit history (LedgerPropertyHistoryService), not for
     * anything readItemStream's existing callers (register materialization) ever needed.
     *
     * @param itemId the item
     * @return the entries, with who made each and when
     */
    List<LedgerEntryRecord> readItemStreamWithMetadata(UUID itemId);

    /**
     * A transaction's entries, whatever their state, in append order: re-fetchable from the transaction's id alone, as
     * the process that commits or aborts it may not be the one that appended them.
     *
     * @param transactionId the transaction
     * @return the entries
     */
    List<LedgerEntry> readTransaction(UUID transactionId);
}
