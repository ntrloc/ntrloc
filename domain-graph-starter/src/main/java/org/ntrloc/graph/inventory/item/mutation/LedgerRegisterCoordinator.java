/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;

import org.springframework.lang.Nullable;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

// The only component permitted to import both ledger and register. Ledger and register must
// never import each other or know about one another's tables/types.
public interface LedgerRegisterCoordinator {

    // Ledger-only: appends entries as UNCOMMITTED, plus stages the corresponding new register
    // rows (also UNCOMMITTED) for any create/update entry. Deletes stage nothing here -- they
    // have no new state to hold, so they're applied directly at commit. actorUserId/createdDate
    // are a single value for the whole batch (see LedgerStoreWriter.append's own note) --
    // threaded unchanged into both the ledger entries and the register rows they stage, so a
    // register row's created_date/updated_date is byte-for-byte identical to the ledger entry
    // that produced it, not an independently-generated, merely-close timestamp.
    //
    // impersonatedByUserId: the admin who actually made the change on the actor's behalf, or null when
    // the actor made it themselves. Recorded on the ledger entries only; the register's
    // created_by/updated_by stay the actor's.
    void prepare(List<LedgerEntry> entries, UUID transactionId, UUID actorUserId, @Nullable UUID impersonatedByUserId,
                 OffsetDateTime createdDate);

    // The actor making the change themselves.
    default void prepare(List<LedgerEntry> entries, UUID transactionId, UUID actorUserId, OffsetDateTime createdDate) {
        prepare(entries, transactionId, actorUserId, null, createdDate);
    }

    // The entries prepare() would ledger, categories decided exactly as prepare() decides them, with nothing left
    // written: staged and previewed in a savepoint that's rolled back. Joins the caller's transaction (not read-only).
    // includeReached: also the items the entries reach through links; otherwise only the entries' own.
    List<LedgerEntry> previewCategories(List<LedgerEntry> entries, UUID actorUserId, OffsetDateTime createdDate, boolean includeReached);

    // Flips the transaction's ledger entries and staged register rows to COMMITTED, deletes the
    // superseded old register row for any update, and applies deletes directly. Resumable from
    // just transactionId -- does not require the same in-memory entries passed to prepare.
    void commit(UUID transactionId, UUID commitId);

    // Discards the transaction's UNCOMMITTED ledger entries and staged register rows. Deletes
    // were never staged, so there's nothing to undo for them.
    void abort(UUID transactionId);
}
