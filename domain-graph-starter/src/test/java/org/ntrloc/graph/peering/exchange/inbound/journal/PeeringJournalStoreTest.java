/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.exchange.PeeringDatabase;
import org.ntrloc.graph.peering.ForeignOrigin;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/**
 * The journal, as peering stores it for the starter (journal_entry): what was received about each proxy, in order,
 * purged when it's taken back.
 */
class PeeringJournalStoreTest {

    private final PeeringJournalStore journal = new PeeringJournalStore(PeeringDatabase.JDBC, new ObjectMapper());
    private final UUID receiver = PeeringDatabase.user();

    @Test
    void anOriginsEntriesAreReadBackInOrder() {
        ForeignOrigin origin = new ForeignOrigin("relationship-" + UUID.randomUUID(), UUID.randomUUID());
        UUID proxy = UUID.randomUUID();
        UUID property = UUID.randomUUID();
        var received = new ProxyReceived(origin, UUID.randomUUID(), Map.of());
        var updated = new ProxyUpdated(origin, Map.of(property, "Widget"));

        journal.append(received, proxy, receiver, OffsetDateTime.now());
        journal.append(updated, proxy, receiver, OffsetDateTime.now());

        assertThat(journal.readOriginStream(origin)).containsExactly(received, updated);
        assertThat(journal.readOriginStream(new ForeignOrigin("elsewhere", origin.id()))).isEmpty();
    }

    @Test
    void purgingTakesEverythingReceivedAboutAnOrigin_andOnlyThat() {
        String source = "relationship-" + UUID.randomUUID();
        ForeignOrigin taken = new ForeignOrigin(source, UUID.randomUUID());
        ForeignOrigin kept = new ForeignOrigin(source, UUID.randomUUID());
        journal.append(new ProxyReceived(taken, UUID.randomUUID(), Map.of()), UUID.randomUUID(), receiver, OffsetDateTime.now());
        journal.append(new ProxyReceived(kept, UUID.randomUUID(), Map.of()), UUID.randomUUID(), receiver, OffsetDateTime.now());

        journal.purge(taken);
        journal.append(new ProxyReclaimed(taken), UUID.randomUUID(), receiver, OffsetDateTime.now());

        assertThat(journal.readOriginStream(taken)).containsExactly(new ProxyReclaimed(taken));
        assertThat(journal.readOriginStream(kept)).hasSize(1);
    }
}
