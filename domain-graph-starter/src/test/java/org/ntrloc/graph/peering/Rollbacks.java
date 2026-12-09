package org.ntrloc.graph.peering;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Undoing an in-memory write if the transaction it was made in rolls back, as a table's row would be. */
final class Rollbacks {

    private Rollbacks() {
    }

    static void onRollback(Runnable undo) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) undo.run();
            }
        });
    }
}
