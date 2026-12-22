package org.ntrloc.graph.peering;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

// Peers nothing can be sent to, as stored (docs/ntrloc-operational-problems-design.md §3.3, core repo): tried again
// after growing waits, or when a peer in maintenance said it would be back; how long it's lasted kept across tries.
class PeerStatesTest {

    private final PeerStates peers = new PeerStates(PeeringDatabase.JDBC);
    private final PeeringRelationshipStore store = new PeeringRelationshipStore(PeeringDatabase.JDBC, PeeringDatabase.SECRETS);
    private final Instant now = Instant.parse("2026-12-20T10:00:00Z");
    private static final PeerFailure REFUSED = PeerFailure.unreachable(PeerFailure.Observed.CONNECTION_REFUSED, "Connection refused");

    @Test
    void tryAfterGrowingWaits_upToFiveMinutes_keepingWhenItBegan() {
        UUID relationship = outbound();
        assertThat(peers.recordFailure(relationship, REFUSED, now).nextProbeAt()).isEqualTo(now.plusSeconds(1));
        assertThat(peers.recordFailure(relationship, REFUSED, now.plusSeconds(1)).nextProbeAt()).isEqualTo(now.plusSeconds(3));
        PeerStates.PeerState state = null;
        for (int i = 0; i < 20; i++) state = peers.recordFailure(relationship, REFUSED, now.plusSeconds(10));
        assertThat(state.nextProbeAt()).isEqualTo(now.plusSeconds(10).plus(Duration.ofMinutes(5)));
        assertThat(state.since()).as("since it began").isEqualTo(now);

        var other = peers.recordFailure(relationship, new PeerFailure(PeerFailure.Kind.NOT_RECOGNISED, null, "no", null, null), now.plusSeconds(20));
        assertThat(other.since()).as("another state starts afresh").isEqualTo(now.plusSeconds(20));
        assertThat(peers.clear(relationship)).isTrue();
        assertThat(peers.of(relationship)).isEmpty();
    }

    @Test
    void aPeerInMaintenance_isTriedWhenItSaidItWouldBeBack() {
        UUID relationship = outbound();
        Instant back = now.plus(Duration.ofHours(2));
        var state = peers.recordFailure(relationship, new PeerFailure(PeerFailure.Kind.MAINTENANCE, null, "Down for maintenance", back, "New server"), now);
        assertThat(state.nextProbeAt()).isEqualTo(back);
        assertThat(state.maintenanceNote()).isEqualTo("New server");
    }

    private UUID outbound() {
        UUID id = UUID.randomUUID();
        store.insertOutbound(new PeeringRelationshipStore.NewOutbound(id, "http://warehouse", "warehouse", "private", "public", "fingerprint",
                PeeringRelationshipStore.OutboundStatus.ACCEPTED, PeeringDatabase.user(), true, null, null,
                List.of(new Delivery.Lend("Product", Delivery.Send.PLACEHOLDER, true))));
        return id;
    }
}
