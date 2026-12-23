/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.PeeringDatabase;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

// How sending over a relationship is going, as stored (docs/ntrloc-operational-problems-design.md §3.3, core repo).
class OutboundStateStoreTest {

    private final OutboundStateStore peers = new OutboundStateStore(PeeringDatabase.JDBC);
    private final PeeringRelationshipStore store = new PeeringRelationshipStore(PeeringDatabase.JDBC, PeeringDatabase.SECRETS);
    private final Instant now = Instant.parse("2026-12-20T10:00:00Z");
    private static final PeerFailure REFUSED = PeerFailure.unreachable(PeerFailure.Observed.CONNECTION_REFUSED, "Connection refused");

    @Test
    void aPeersState_isKeptAsSaved_untilCleared() {
        UUID relationship = outbound();
        var saved = new OutboundStateStore.PeerState(relationship, OutboundStateStore.State.MAINTENANCE, now, null, "Down for maintenance",
                now.plus(Duration.ofHours(2)), "New server", 3, now.plus(Duration.ofHours(2)));
        peers.save(saved);
        assertThat(peers.of(relationship)).contains(saved);
        assertThat(peers.all()).contains(saved);

        assertThat(peers.clear(relationship)).isTrue();
        assertThat(peers.of(relationship)).isEmpty();
    }

    @Test
    void deliverySequencesAndChecks_carryOnThroughABlock_andClearingItLeavesThem() {
        UUID relationship = outbound();
        assertThat(peers.takeDeliverySequences(relationship, 3)).as("the first of 1-3").isEqualTo(1);
        peers.recordCheck(relationship, "Timed out");
        peers.save(REFUSED.after(relationship, java.util.Optional.empty(), now));

        assertThat(peers.takeDeliverySequences(relationship, 2)).as("the first of 4-5").isEqualTo(4);
        assertThat(peers.lastCheck(relationship).error()).isEqualTo("Timed out");

        assertThat(peers.clear(relationship)).isTrue();
        assertThat(peers.clear(relationship)).as("already clear").isFalse();
        assertThat(peers.of(relationship)).isEmpty();
        assertThat(peers.takeDeliverySequences(relationship, 1)).isEqualTo(6);
        assertThat(peers.lastCheck(relationship).at()).isNotNull();
    }

    @Test
    void aRelationshipNeverChecked_hasNoLastCheck() {
        assertThat(peers.lastCheck(outbound())).isEqualTo(new OutboundStateStore.LastCheck(null, null));
    }

    private UUID outbound() {
        UUID id = UUID.randomUUID();
        store.insertOutbound(new PeeringRelationshipStore.NewOutbound(id, "http://warehouse", "warehouse", "private", "public", "fingerprint",
                PeeringRelationshipStore.OutboundStatus.ACCEPTED, PeeringDatabase.user(), true, null, null,
                List.of(new Delivery.Lend("Product", Delivery.Send.PLACEHOLDER, true))));
        return id;
    }
}
