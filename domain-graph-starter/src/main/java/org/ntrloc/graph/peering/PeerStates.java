package org.ntrloc.graph.peering;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;

/**
 * Peers nothing can be sent to now (docs/ntrloc-operational-problems-design.md §3.3, core repo), stored so a restart
 * neither retries at once nor forgets how long a peer has been unreachable, and every node agrees. Such a peer gets
 * only a probe, at its next_probe_at: 1s after the first failure, doubling to five minutes; a peer down for maintenance,
 * at the time it said it would be back.
 */
class PeerStates {

    static final Duration MAX_PROBE_WAIT = Duration.ofMinutes(5);

    enum State { UNREACHABLE, MAINTENANCE, NOT_RECOGNISED }

    record PeerState(UUID relationshipId, State state, Instant since, @Nullable PeerFailure.Observed observed, @Nullable String detail,
                     @Nullable Instant maintenanceUntil, @Nullable String maintenanceNote, int failures, Instant nextProbeAt) {
    }

    private final JdbcClient jdbc;

    PeerStates(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<PeerState> of(UUID relationshipId) {
        return jdbc.sql("SELECT * FROM peering_peer_state WHERE relationship_id = :id").param("id", relationshipId).query(PeerStates::read).optional();
    }

    List<PeerState> all() {
        return jdbc.sql("SELECT * FROM peering_peer_state").query(PeerStates::read).list();
    }

    /**
     * Records why the peer couldn't be sent to (not ENDED: the relationship's check records that), and when to probe
     * next. A peer staying in the same state keeps its since; one entering another starts afresh.
     */
    PeerState recordFailure(UUID relationshipId, PeerFailure failure, Instant now) {
        State state = State.valueOf(failure.kind().name());
        var before = of(relationshipId).filter(s -> s.state() == state);
        int failures = before.map(PeerState::failures).orElse(0) + 1;
        Instant since = before.map(PeerState::since).orElse(now);
        Instant next = switch (state) {
            case MAINTENANCE -> failure.until() != null && failure.until().isAfter(now) ? failure.until() : now.plus(wait(failures));
            case NOT_RECOGNISED -> now.plus(MAX_PROBE_WAIT);
            case UNREACHABLE -> now.plus(wait(failures));
        };
        jdbc.sql("""
                INSERT INTO peering_peer_state (relationship_id, state, since, observed, detail, maintenance_until, maintenance_note, failures, next_probe_at)
                VALUES (:id, :state, :since, :observed, :detail, :until, :note, :failures, :next)
                ON CONFLICT (relationship_id) DO UPDATE SET state = EXCLUDED.state, since = EXCLUDED.since, observed = EXCLUDED.observed,
                    detail = EXCLUDED.detail, maintenance_until = EXCLUDED.maintenance_until, maintenance_note = EXCLUDED.maintenance_note,
                    failures = EXCLUDED.failures, next_probe_at = EXCLUDED.next_probe_at
                """).param("id", relationshipId).param("state", state.name()).param("since", at(since))
                .param("observed", failure.observed() == null ? null : failure.observed().name()).param("detail", failure.detail())
                .param("until", failure.until() == null ? null : at(failure.until())).param("note", failure.note())
                .param("failures", failures).param("next", at(next)).update();
        return of(relationshipId).orElseThrow();
    }

    /** The peer answered: it can be sent to again. True if it couldn't before. */
    boolean clear(UUID relationshipId) {
        return jdbc.sql("DELETE FROM peering_peer_state WHERE relationship_id = :id").param("id", relationshipId).update() > 0;
    }

    /** Probe at once, rather than at the next probe's time (an admin's "Try now"). */
    void probeNow(UUID relationshipId) {
        jdbc.sql("UPDATE peering_peer_state SET next_probe_at = now() WHERE relationship_id = :id").param("id", relationshipId).update();
    }

    private static Duration wait(int failures) {
        Duration wait = Duration.ofSeconds(1L << Math.min(failures - 1, 20));
        return wait.compareTo(MAX_PROBE_WAIT) > 0 ? MAX_PROBE_WAIT : wait;
    }

    private static OffsetDateTime at(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static @Nullable Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static PeerState read(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        String observed = rs.getString("observed");
        return new PeerState(rs.getObject("relationship_id", UUID.class), State.valueOf(rs.getString("state")), instant(rs, "since"),
                observed == null ? null : PeerFailure.Observed.valueOf(observed), rs.getString("detail"), instant(rs, "maintenance_until"),
                rs.getString("maintenance_note"), rs.getInt("failures"), instant(rs, "next_probe_at"));
    }
}
