package org.ntrloc.graph.peering;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.ClosedChannelException;
import java.time.Instant;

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
}
