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

/**
 * The only component permitted to import both ledger and register. Ledger and register must never import each other or
 * know about one another's tables/types.
 */
public interface LedgerRegisterCoordinator {

    /**
     * Appends the entries as UNCOMMITTED and stages their register rows (deletes stage nothing; they apply at commit).
     * The actor and date are the batch's, so register rows match their entries exactly; impersonatedByUserId goes on
     * the ledger only.
     *
     * @param entries the entries
     * @param transactionId the transaction
     * @param actorUserId who makes them
     * @param impersonatedByUserId the admin acting for them, if any
     * @param createdDate when
     */
    void prepare(List<LedgerEntry> entries, UUID transactionId, UUID actorUserId, @Nullable UUID impersonatedByUserId,
                 OffsetDateTime createdDate);

    /**
     * The actor making the change themselves.
     *
     * @param entries the entries
     * @param transactionId the transaction
     * @param actorUserId who makes them
     * @param createdDate when
     */
    default void prepare(List<LedgerEntry> entries, UUID transactionId, UUID actorUserId, OffsetDateTime createdDate) {
        prepare(entries, transactionId, actorUserId, null, createdDate);
    }

    /**
     * The entries prepare() would ledger, categories decided exactly as prepare() decides them, with nothing left
     * written: staged and previewed in a savepoint that's rolled back. Joins the caller's transaction (not read-only).
     * includeReached: also the items the entries reach through links; otherwise only the entries' own.
     *
     * @param entries the entries
     * @param actorUserId who would make them
     * @param createdDate when
     * @param includeReached whether to include the items they reach through links
     * @return the entries, with their categories decided
     */
    List<LedgerEntry> previewCategories(List<LedgerEntry> entries, UUID actorUserId, OffsetDateTime createdDate, boolean includeReached);

    /**
     * Flips the transaction's ledger entries and staged register rows to COMMITTED, deletes the superseded old register
     * row for any update, and applies deletes directly. Resumable from just transactionId -- does not require the same
     * in-memory entries passed to prepare.
     *
     * @param transactionId the transaction
     * @param commitId the commit
     */
    void commit(UUID transactionId, UUID commitId);

    /**
     * Discards the transaction's UNCOMMITTED ledger entries and staged register rows. Deletes were never staged, so
     * there's nothing to undo for them.
     *
     * @param transactionId the transaction
     */
    void abort(UUID transactionId);
}
