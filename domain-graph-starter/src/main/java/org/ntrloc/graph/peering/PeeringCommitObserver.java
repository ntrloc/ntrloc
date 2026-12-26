/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering;

import java.util.List;
import java.util.UUID;

import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;

/**
 * Told of every item and link change as it commits: a peering implementation's way to hear what may need
 * to go to its peers. Called inside the committing transaction, after the change is in place, so anything
 * the observer writes (an outbox row) commits or rolls back with the change itself; nothing is ever sent
 * for a change that didn't happen, and nothing that happened is missed. An observer that throws fails the
 * commit, so it should write and return, leaving delivery to happen later.
 *
 * <p>With no observer registered (no peering implementation installed), committing does nothing extra.
 */
public interface PeeringCommitObserver {

    /**
     * entries: the transaction's ledger entries, as committed, in ledger order.
     *
     * @param transactionId the transaction
     * @param commitId the commit
     * @param entries the transaction's ledger entries, as committed, in ledger order
     */
    void committed(UUID transactionId, UUID commitId, List<LedgerEntry> entries);
}
