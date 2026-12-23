/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import org.ntrloc.graph.peering.exchange.PeeringClient;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.ClosedChannelException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import javax.net.ssl.SSLHandshakeException;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

// Why nothing could be sent to a peer, as the admin is told (docs/ntrloc-operational-problems-design.md §3.3, core repo).
class PeerFailureTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void whatTheNetworkSays_isWhatWasObserved() {
        assertThat(PeerFailure.of(new ConnectException()).observed()).isEqualTo(PeerFailure.Observed.CONNECTION_REFUSED);
        assertThat(PeerFailure.of(new IOException("x", new UnknownHostException("warehouse.example"))).observed()).isEqualTo(PeerFailure.Observed.NAME_NOT_FOUND);
        assertThat(PeerFailure.of(new HttpTimeoutException("request timed out")).observed()).isEqualTo(PeerFailure.Observed.TIMED_OUT);
        assertThat(PeerFailure.of(new SSLHandshakeException("PKIX path building failed")).observed()).isEqualTo(PeerFailure.Observed.CERTIFICATE);
    }

    @Test
    void aRefusedConnectionWithNoMessage_isSaidInWords() {
        var refused = new ConnectException(null);
        refused.initCause(new ClosedChannelException());
        assertThat(PeerFailure.of(refused).detail()).isEqualTo("Connection refused");
    }

    @Test
    void whatThePeerAnswers_saysWhetherItsDown_inMaintenance_orDoesntRecogniseUs() {
        assertThat(PeerFailure.of(new PeeringClient.Response(502, "Bad Gateway"), JSON).observed()).isEqualTo(PeerFailure.Observed.GATEWAY_ERROR);
        assertThat(PeerFailure.of(new PeeringClient.Response(503, ""), JSON).observed()).isEqualTo(PeerFailure.Observed.GATEWAY_ERROR);
        assertThat(PeerFailure.of(new PeeringClient.Response(401, ""), JSON).kind()).isEqualTo(PeerFailure.Kind.NOT_RECOGNISED);
        assertThat(PeerFailure.of(new PeeringClient.Response(403, "{\"message\":\"revoked\"}"), JSON).kind()).isEqualTo(PeerFailure.Kind.ENDED);

        var maintenance = PeerFailure.of(new PeeringClient.Response(503,
                "{\"message\":\"Down for maintenance\",\"maintenance\":{\"until\":\"2026-12-20T14:00:00Z\",\"note\":\"New server\"}}"), JSON);
        assertThat(maintenance.kind()).isEqualTo(PeerFailure.Kind.MAINTENANCE);
        assertThat(maintenance.until()).isEqualTo(Instant.parse("2026-12-20T14:00:00Z"));
        assertThat(maintenance.note()).isEqualTo("New server");
    }

    // Unsigned, an answer can't say the relationship ended; but a gateway's error, or a target that can't sign because it
    // doesn't know the relationship, still says something.
    @Test
    void anUnsignedAnswer_saysOnlyWhatItCanBeTrustedTo() {
        assertThat(PeerFailure.of(new PeeringClient.UnverifiedResponse("unsigned", 403, new byte[0])).kind()).isEqualTo(PeerFailure.Kind.UNREACHABLE);
        assertThat(PeerFailure.of(new PeeringClient.UnverifiedResponse("unsigned", 401, new byte[0])).kind()).isEqualTo(PeerFailure.Kind.NOT_RECOGNISED);
        assertThat(PeerFailure.of(new PeeringClient.UnverifiedResponse("unsigned", 504, new byte[0])).observed()).isEqualTo(PeerFailure.Observed.GATEWAY_ERROR);
    }

    // When a peer nothing can be sent to is tried next (§3.3): after growing waits, or when one in maintenance said it
    // would be back; how long it's lasted kept across tries.
    @Test
    void tryAfterGrowingWaits_upToFiveMinutes_keepingWhenItBegan() {
        UUID relationship = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-20T10:00:00Z");
        var refused = PeerFailure.unreachable(PeerFailure.Observed.CONNECTION_REFUSED, "Connection refused");

        var first = refused.after(relationship, Optional.empty(), now);
        assertThat(first.nextProbeAt()).isEqualTo(now.plusSeconds(1));
        var second = refused.after(relationship, Optional.of(first), now.plusSeconds(1));
        assertThat(second.nextProbeAt()).isEqualTo(now.plusSeconds(3));
        var state = second;
        for (int i = 0; i < 20; i++) state = refused.after(relationship, Optional.of(state), now.plusSeconds(10));
        assertThat(state.nextProbeAt()).isEqualTo(now.plusSeconds(10).plus(Duration.ofMinutes(5)));
        assertThat(state.since()).as("since it began").isEqualTo(now);

        var other = new PeerFailure(PeerFailure.Kind.NOT_RECOGNISED, null, "no", null, null).after(relationship, Optional.of(state), now.plusSeconds(20));
        assertThat(other.since()).as("another state starts afresh").isEqualTo(now.plusSeconds(20));
        assertThat(other.failures()).isEqualTo(1);
    }

    @Test
    void aPeerInMaintenance_isTriedWhenItSaidItWouldBeBack() {
        Instant now = Instant.parse("2026-12-20T10:00:00Z");
        Instant back = now.plus(Duration.ofHours(2));
        var state = new PeerFailure(PeerFailure.Kind.MAINTENANCE, null, "Down for maintenance", back, "New server")
                .after(UUID.randomUUID(), Optional.empty(), now);
        assertThat(state.nextProbeAt()).isEqualTo(back);
        assertThat(state.maintenanceNote()).isEqualTo("New server");
    }
}
