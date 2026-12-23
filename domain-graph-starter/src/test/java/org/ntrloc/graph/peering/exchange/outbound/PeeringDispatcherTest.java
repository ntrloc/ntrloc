/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.OutboundHandshake;
import org.ntrloc.graph.peering.exchange.PeeringDatabase;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.runtime.problem.ProblemsChanged;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.OutboundStatus;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import tools.jackson.databind.ObjectMapper;

// What the dispatcher makes of a target's answer (docs/ntrloc-operational-problems-design.md §3.4, §3.5, core repo).
class PeeringDispatcherTest {

    private final PeeringOutboxStore outbox = new PeeringOutboxStore(PeeringDatabase.JDBC);
    private final PeeringRelationshipStore store = new PeeringRelationshipStore(PeeringDatabase.JDBC, PeeringDatabase.SECRETS);
    private final PeeringDispatcher dispatcher = new PeeringDispatcher(new PeeringRelationshipService(store, null), outbox,
            new PeeringContentOutboxStore(PeeringDatabase.JDBC), null, null, new ObjectMapper(),
            none(OutboundHandshake.class), none(PeeringTypeLending.class), null, Duration.ofMinutes(5), none(ProblemsChanged.class), null,
            Clock.fixed(Instant.now(), ZoneOffset.UTC));

    // A message the target couldn't apply, for a reason that may pass, is sent again later; refused again, it waits
    // longer before the next try, so a target that keeps failing isn't asked over and over. The clock stands still, so
    // a later time to go again can only be a longer wait.
    @Test
    void aMessageRefusedAgain_waitsLongerBeforeItsNextTry() {
        UUID relationship = UUID.randomUUID();
        store.insertOutbound(new PeeringRelationshipStore.NewOutbound(relationship, "http://warehouse", "warehouse", "private", "public",
                "fingerprint", OutboundStatus.ACCEPTED, PeeringDatabase.user(), true, null, null, List.of()));
        var outbound = store.outbound(relationship).orElseThrow();
        outbox.enqueue(relationship, Delivery.Kind.ITEM_CREATED, UUID.randomUUID(), UUID.randomUUID(), null);
        outbox.assignDeliverySequence(outbox.lockPending(relationship, 10).getFirst().id(), 1);
        var failed = new Delivery.Outcome(List.of(), List.of(new Delivery.Refused(1, Delivery.Reason.FAILED, "lock timeout")));

        dispatcher.recordOutcome(outbound, outbox.lockPending(relationship, 10), failed);
        Instant first = outbox.lockPending(relationship, 10).getFirst().nextAttemptAt();
        dispatcher.recordOutcome(outbound, outbox.lockPending(relationship, 10), failed);
        Instant second = outbox.lockPending(relationship, 10).getFirst().nextAttemptAt();

        assertThat(first).isNotNull();
        assertThat(second).isAfter(first);
    }

    private static <T> org.springframework.beans.factory.ObjectProvider<T> none(Class<T> type) {
        return new StaticListableBeanFactory().getBeanProvider(type);
    }
}
