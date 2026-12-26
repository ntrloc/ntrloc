/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.ForeignOrigin;
import java.time.OffsetDateTime;
import java.util.UUID;


/**
 * Writing the journal. Only the journal/register coordinator holds this: it keeps the journal, the register and the
 * origin mappings consistent, as the ledger/register coordinator does for local items.
 */
public interface JournalStoreWriter {

    /**
     * Appends an entry.
     *
     * @param entry the entry
     * @param itemId the local proxy the entry concerns
     * @param receivedBy the user the receiver writes as (a real security_user, as the register's created_by needs one)
     * @param receivedDate when it arrived
     */
    void append(JournalEntry entry, UUID itemId, UUID receivedBy, OffsetDateTime receivedDate);

    /**
     * Removes everything received about origin: reclaiming takes the data back (lending, not giving).
     *
     * @param origin the foreign item
     */
    void purge(ForeignOrigin origin);
}
