package org.ntrloc.graph.peering;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.time.Instant;
import java.util.Map;

import javax.net.ssl.SSLException;

import org.springframework.lang.Nullable;

import tools.jackson.databind.ObjectMapper;

/**
 * Why nothing could be sent to a peer (docs/ntrloc-operational-problems-design.md §3.3, core repo): it can't be
 * reached, with what was observed, since the cause can't be known but the observation points at it; it's down for
 * maintenance, with until when and why; or it doesn't recognise this domain. A relationship that has ended is none of
 * these: the relationship's check records that.
 */
record PeerFailure(Kind kind, @Nullable Observed observed, String detail, @Nullable Instant until, @Nullable String note) {

    enum Kind { UNREACHABLE, MAINTENANCE, NOT_RECOGNISED, ENDED }

    /** What was seen of a peer that couldn't be reached. */
    enum Observed { NAME_NOT_FOUND, CONNECTION_REFUSED, TIMED_OUT, GATEWAY_ERROR, CERTIFICATE, OTHER }

    static PeerFailure unreachable(Observed observed, String detail) {
        return new PeerFailure(Kind.UNREACHABLE, observed, detail, null, null);
    }

    /** From an exception sending to the peer: what it says of the network. */
    static PeerFailure of(Exception e) {
        if (e instanceof PeeringClient.UnverifiedResponse unverified) return unverified(unverified);
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof UnknownHostException || t instanceof UnresolvedAddressException) return unreachable(Observed.NAME_NOT_FOUND, describe(e));
        }
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof HttpTimeoutException || t instanceof SocketTimeoutException) return unreachable(Observed.TIMED_OUT, describe(e));
            if (t instanceof SSLException) return unreachable(Observed.CERTIFICATE, describe(e));
            if (t instanceof ConnectException) return unreachable(Observed.CONNECTION_REFUSED, describe(e));
        }
        return unreachable(Observed.OTHER, describe(e));
    }

    /** From an answer that isn't a success. 503 with a maintenance notice is maintenance; 502, 503 and 504 otherwise, a gateway's. */
    static PeerFailure of(PeeringClient.Response response, ObjectMapper objectMapper) {
        int status = response.status();
        if (status == 401) return new PeerFailure(Kind.NOT_RECOGNISED, null, "It doesn't recognise this domain's signature", null, null);
        if (status == 403) return new PeerFailure(Kind.ENDED, null, response.body() == null ? "" : OutboundRelationships.abbreviate(response.body()), null, null);
        if (status == 503) {
            var maintenance = maintenance(response.body(), objectMapper);
            if (maintenance != null) return maintenance;
        }
        String detail = "HTTP " + status + (response.body() == null || response.body().isBlank() ? "" : ": " + OutboundRelationships.abbreviate(response.body()));
        return unreachable(status == 502 || status == 503 || status == 504 ? Observed.GATEWAY_ERROR : Observed.OTHER, detail);
    }

    // An answer that isn't signed can't be trusted to say anything about the relationship (so never that it ended), but
    // what it says of the way there is worth showing: a gateway's error; a target that doesn't know the relationship
    // can't sign, so a 401 is one that doesn't recognise it; one down for maintenance says so, for anyone.
    private static PeerFailure unverified(PeeringClient.UnverifiedResponse e) {
        int status = e.response().status();
        if (status == 401) return new PeerFailure(Kind.NOT_RECOGNISED, null, "It doesn't recognise this relationship", null, null);
        if (status == 503) {
            var maintenance = maintenance(e.response().body(), JSON);
            if (maintenance != null) return maintenance;
        }
        return unreachable(status == 502 || status == 503 || status == 504 ? Observed.GATEWAY_ERROR : Observed.OTHER, e.getMessage());
    }

    private static final ObjectMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();

    private static @Nullable PeerFailure maintenance(@Nullable String body, ObjectMapper objectMapper) {
        if (body == null || body.isBlank()) return null;
        try {
            Map<?, ?> answer = objectMapper.readValue(body, Map.class);
            if (!(answer.get("maintenance") instanceof Map<?, ?> notice)) return null;
            Object until = notice.get("until");
            Object note = notice.get("note");
            return new PeerFailure(Kind.MAINTENANCE, null, "Down for maintenance", until == null ? null : Instant.parse(String.valueOf(until)),
                    note == null ? null : String.valueOf(note));
        } catch (RuntimeException e) {
            return null;
        }
    }

    // What was seen, in words: the first message along the causes, else what the observation is, plainly.
    private static String describe(Exception e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t.getMessage() != null && !t.getMessage().isBlank()) return t.getMessage();
        }
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConnectException) return "Connection refused";
            if (t instanceof HttpTimeoutException || t instanceof SocketTimeoutException) return "Timed out";
        }
        return e.getClass().getSimpleName();
    }
}
