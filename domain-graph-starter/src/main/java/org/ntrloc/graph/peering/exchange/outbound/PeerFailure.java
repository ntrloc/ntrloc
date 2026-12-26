/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import org.ntrloc.graph.peering.exchange.OutboundHandshake;
import org.ntrloc.graph.peering.exchange.PeeringClient;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import javax.net.ssl.SSLException;

import org.springframework.lang.Nullable;

import tools.jackson.databind.ObjectMapper;

/**
 * Why nothing could be sent to a peer: it can't be reached, with what was observed, since the cause can't be known but
 * the observation points at it; it's down for maintenance, with until when and why; or it doesn't recognise this
 * domain. A relationship that has ended is none of
 * these: the relationship's check records that.
 *
 * @param kind what kind of failure
 * @param observed what was seen, for an unreachable peer
 * @param detail what went wrong
 * @param until until when it's down, for maintenance
 * @param note why it's down, for maintenance
 */
public record PeerFailure(Kind kind, @Nullable Observed observed, String detail, @Nullable Instant until, @Nullable String note) {

    /** Why a peer couldn't be sent to. */
    public enum Kind {
        /** The peer couldn't be reached. */
        UNREACHABLE,

        /** The peer is down for maintenance. */
        MAINTENANCE,

        /** The peer doesn't recognise this domain. */
        NOT_RECOGNISED,

        /** The peer says the relationship has ended. */
        ENDED
    }

    /** What was seen of a peer that couldn't be reached. */
    public enum Observed {
        /** Its host name didn't resolve. */
        NAME_NOT_FOUND,

        /** It refused the connection. */
        CONNECTION_REFUSED,

        /** It didn't answer in time. */
        TIMED_OUT,

        /** A gateway in front of it answered 502, 503 or 504. */
        GATEWAY_ERROR,

        /** The TLS connection failed, as for a certificate it doesn't trust. */
        CERTIFICATE,

        /** Anything else. */
        OTHER
    }

    static final Duration MAX_PROBE_WAIT = Duration.ofMinutes(5);

    /**
     * The peer's state after this failure (not ENDED: the relationship's check records that). One staying in the same
     * state keeps its since; one entering another starts afresh. It's probed next 1s after the first failure, doubling
     * to five minutes; down for maintenance, at the time it said it would be back.
     */
    OutboundStateStore.PeerState after(UUID relationshipId, Optional<OutboundStateStore.PeerState> before, Instant now) {
        var state = OutboundStateStore.State.valueOf(kind.name());
        var same = before.filter(s -> s.state() == state);
        int failures = same.map(OutboundStateStore.PeerState::failures).orElse(0) + 1;
        Instant since = same.map(OutboundStateStore.PeerState::since).orElse(now);
        Instant next = switch (state) {
            case MAINTENANCE -> until != null && until.isAfter(now) ? until : now.plus(wait(failures));
            case NOT_RECOGNISED -> now.plus(MAX_PROBE_WAIT);
            case UNREACHABLE -> now.plus(wait(failures));
        };
        return new OutboundStateStore.PeerState(relationshipId, state, since, observed, detail, until, note, failures, next);
    }

    private static Duration wait(int failures) {
        Duration wait = Duration.ofSeconds(1L << Math.min(failures - 1, 20));
        return wait.compareTo(MAX_PROBE_WAIT) > 0 ? MAX_PROBE_WAIT : wait;
    }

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
        if (status == 403) return new PeerFailure(Kind.ENDED, null, response.body() == null ? "" : OutboundHandshake.abbreviate(response.body()), null, null);
        if (status == 503) {
            var maintenance = maintenance(response.body(), objectMapper);
            if (maintenance != null) return maintenance;
        }
        String detail = "HTTP " + status + (response.body() == null || response.body().isBlank() ? "" : ": " + OutboundHandshake.abbreviate(response.body()));
        return unreachable(status == 502 || status == 503 || status == 504 ? Observed.GATEWAY_ERROR : Observed.OTHER, detail);
    }

    /**
     * An answer that isn't signed can't be trusted to say anything about the relationship (so never that it ended), but
     * what it says of the way there is worth showing: a gateway's error; a target that doesn't know the relationship
     * can't sign, so a 401 is one that doesn't recognise it; one down for maintenance says so, for anyone.
     */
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

    /** What was seen, in words: the first message along the causes, else what the observation is, plainly. */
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
