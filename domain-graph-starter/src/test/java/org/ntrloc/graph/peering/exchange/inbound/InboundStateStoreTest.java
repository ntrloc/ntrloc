/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.exchange.PeeringDatabase;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

// What's applied over a relationship, message by message, so none is applied twice (operational problems §3.6).
class InboundStateStoreTest {

    private final PeeringRelationshipStore store = new PeeringRelationshipStore(PeeringDatabase.JDBC, PeeringDatabase.SECRETS);
    private final InboundStateStore states = new InboundStateStore(PeeringDatabase.JDBC);

    @Test
    void whatsApplied_isKnownMessageByMessage_outOfSequence_andTheMarkFoldsInWhatsAppliedWithoutAGap() {
        UUID relationship = inbound();
        states.recordApplied(relationship, 1);
        states.recordApplied(relationship, 3); // 2 is held at the source
        states.recordApplied(relationship, 4);

        assertThat(states.appliedAmong(relationship, List.of(1L, 2L, 3L, 4L, 5L))).containsExactlyInAnyOrder(1L, 3L, 4L);
        assertThat(states.of(relationship).lastAppliedSequence()).isEqualTo(1);

        states.recordApplied(relationship, 2);
        assertThat(states.of(relationship).lastAppliedSequence()).as("folded in").isEqualTo(4);
        assertThat(states.appliedAmong(relationship, List.of(2L, 4L, 5L))).containsExactlyInAnyOrder(2L, 4L);
        assertThat(PeeringDatabase.JDBC.sql("SELECT count(*) FROM peering_inbound_applied WHERE inbound_id = :id").param("id", relationship)
                .query(Long.class).single()).as("forgotten once the mark passes").isZero();

        states.recordApplied(relationship, 3);
        assertThat(states.of(relationship).lastAppliedSequence()).as("applied again: nothing changes").isEqualTo(4);
    }

    @Test
    void aLongRunAboveAGap_foldsInPastAPage() {
        UUID relationship = inbound();
        for (long s = 2; s <= 1_200; s++) states.recordApplied(relationship, s);
        states.recordApplied(relationship, 1);
        assertThat(states.of(relationship).lastAppliedSequence()).isEqualTo(1_200);
    }

    @Test
    void whenAnythingLastArrived_isKnown_beforeAnythingIsApplied() {
        UUID relationship = inbound();
        assertThat(states.of(relationship).lastReceivedAt()).isNull();

        states.recordReceived(relationship);

        assertThat(states.of(relationship).lastReceivedAt()).isNotNull();
        assertThat(states.of(relationship).lastAppliedSequence()).isZero();
    }

    private UUID inbound() {
        return store.insertInbound(new PeeringRelationshipStore.NewInbound("product", "public", "fingerprint", null, false, "private", "public",
                "fingerprint", List.of()));
    }
}
