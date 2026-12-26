/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import org.springframework.lang.Nullable;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Writing the ledger. Only the ledger/register coordinator holds this: it keeps the ledger and the register consistent,
 * so nothing else may write either.
 */
public interface LedgerStoreWriter {

    /**
     * Appends entries as UNCOMMITTED, unseen until commit(transactionId). One actor and one moment for the whole batch,
     * createdDate supplied so the register rows carry the same; impersonatedBy is the admin acting for createdBy, if
     * any.
     *
     * @param entries the entries
     * @param transactionId the transaction
     * @param createdBy who made them
     * @param impersonatedBy the admin acting for createdBy, if any
     * @param createdDate when
     */
    void append(List<LedgerEntry> entries, UUID transactionId, UUID createdBy, @Nullable UUID impersonatedBy, OffsetDateTime createdDate);

    /**
     * Made by createdBy themselves.
     *
     * @param entries the entries
     * @param transactionId the transaction
     * @param createdBy who made them
     * @param createdDate when
     */
    default void append(List<LedgerEntry> entries, UUID transactionId, UUID createdBy, OffsetDateTime createdDate) {
        append(entries, transactionId, createdBy, null, createdDate);
    }

    /**
     * Commits a transaction's entries.
     *
     * @param transactionId the transaction
     * @param commitId the commit
     */
    void commit(UUID transactionId, UUID commitId);

    /**
     * Deletes transactionId's UNCOMMITTED entries outright, rather than marking them aborted.
     *
     * @param transactionId the transaction
     */
    void abort(UUID transactionId);
}
