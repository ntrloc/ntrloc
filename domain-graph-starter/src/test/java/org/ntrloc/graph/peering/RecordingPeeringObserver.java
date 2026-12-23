/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.springframework.stereotype.Component;

// A PeeringCommitObserver in the shared test context, as an installed peering implementation's would be. Records
// only between start() and stop(), so every other test's commits pass through untouched.
@Component
public class RecordingPeeringObserver implements PeeringCommitObserver {

    public record Committed(UUID transactionId, UUID commitId, List<LedgerEntry> entries) {}

    private final List<Committed> committed = new CopyOnWriteArrayList<>();
    private volatile boolean recording;

    @Override
    public void committed(UUID transactionId, UUID commitId, List<LedgerEntry> entries) {
        if (recording) committed.add(new Committed(transactionId, commitId, entries));
    }

    public void start() {
        committed.clear();
        recording = true;
    }

    public void stop() {
        recording = false;
        committed.clear();
    }

    public List<Committed> committed() {
        return List.copyOf(committed);
    }
}
