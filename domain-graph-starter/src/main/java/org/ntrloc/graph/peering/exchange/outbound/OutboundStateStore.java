/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;

/**
 * How sending over each outbound relationship is going (peering_outbound_state): the delivery sequences handed out, the
 * last status check, and peers nothing can be sent to now, stored so a restart neither retries at once nor forgets how
 * long a peer has been unreachable, and every node agrees. When such a peer is probed next is PeerFailure's to say.
 */
public class OutboundStateStore {

    /** Why nothing can be sent to a peer now. */
    public enum State {
        /** The peer can't be reached. */
        UNREACHABLE,

        /** The peer is down for maintenance. */
        MAINTENANCE,

        /** The peer doesn't recognise this domain. */
        NOT_RECOGNISED
    }

    /**
     * A peer that can't be sent to now.
     *
     * @param relationshipId the relationship
     * @param state why
     * @param since since when
     * @param observed what was seen, for an unreachable peer
     * @param detail what went wrong
     * @param maintenanceUntil until when it's down, for maintenance
     * @param maintenanceNote why it's down, for maintenance
     * @param failures how many attempts have failed
     * @param nextProbeAt when it's next probed
     */
    public record PeerState(UUID relationshipId, State state, Instant since, @Nullable PeerFailure.Observed observed, @Nullable String detail,
                     @Nullable Instant maintenanceUntil, @Nullable String maintenanceNote, int failures, Instant nextProbeAt) {
    }

    /**
     * The last status check of a relationship: when, and what went wrong with it (null if nothing did).
     *
     * @param at when; null if never
     * @param error what went wrong; null if nothing did
     */
    public record LastCheck(@Nullable Instant at, @Nullable String error) {
    }

    private final JdbcClient jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc runs the SQL
     */
    public OutboundStateStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Why nothing can be sent over a relationship now.
     *
     * @param relationshipId the relationship
     * @return its state, or empty if it can be sent to
     */
    public Optional<PeerState> of(UUID relationshipId) {
        return jdbc.sql("SELECT * FROM peering_outbound_state WHERE relationship_id = :id AND state IS NOT NULL").param("id", relationshipId)
                .query(OutboundStateStore::read).optional();
    }

    /**
     * Every peer that can't be sent to now.
     *
     * @return their states
     */
    public List<PeerState> all() {
        return jdbc.sql("SELECT * FROM peering_outbound_state WHERE state IS NOT NULL").query(OutboundStateStore::read).list();
    }

    /** Saves a peer's state: the block's columns, leaving the delivery sequence and last check as they are. */
    void save(PeerState state) {
        jdbc.sql("""
                INSERT INTO peering_outbound_state (relationship_id, state, since, observed, detail, maintenance_until, maintenance_note, failures, next_probe_at)
                VALUES (:id, :state, :since, :observed, :detail, :until, :note, :failures, :next)
                ON CONFLICT (relationship_id) DO UPDATE SET state = EXCLUDED.state, since = EXCLUDED.since, observed = EXCLUDED.observed,
                    detail = EXCLUDED.detail, maintenance_until = EXCLUDED.maintenance_until, maintenance_note = EXCLUDED.maintenance_note,
                    failures = EXCLUDED.failures, next_probe_at = EXCLUDED.next_probe_at
                """).param("id", state.relationshipId()).param("state", state.state().name()).param("since", at(state.since()))
                .param("observed", state.observed() == null ? null : state.observed().name()).param("detail", state.detail())
                .param("until", state.maintenanceUntil() == null ? null : at(state.maintenanceUntil())).param("note", state.maintenanceNote())
                .param("failures", state.failures()).param("next", at(state.nextProbeAt())).update();
    }

    /** The peer answered: it can be sent to again. True if it couldn't before. */
    boolean clear(UUID relationshipId) {
        return jdbc.sql("""
                UPDATE peering_outbound_state SET state = NULL, since = NULL, observed = NULL, detail = NULL, maintenance_until = NULL,
                    maintenance_note = NULL, failures = 0, next_probe_at = NULL
                WHERE relationship_id = :id AND state IS NOT NULL
                """).param("id", relationshipId).update() > 0;
    }

    /**
     * Probe at once, rather than at the next probe's time (an admin's "Try now").
     *
     * @param relationshipId the relationship
     */
    public void probeNow(UUID relationshipId) {
        jdbc.sql("UPDATE peering_outbound_state SET next_probe_at = now() WHERE relationship_id = :id AND state IS NOT NULL")
                .param("id", relationshipId).update();
    }

    /** Hands out the next count delivery sequence numbers over a relationship; the first is returned. */
    long takeDeliverySequences(UUID relationshipId, int count) {
        return jdbc.sql("""
                INSERT INTO peering_outbound_state (relationship_id, last_delivery_sequence) VALUES (:id, :count)
                ON CONFLICT (relationship_id) DO UPDATE SET last_delivery_sequence = peering_outbound_state.last_delivery_sequence + :count
                RETURNING last_delivery_sequence - :count + 1
                """).param("id", relationshipId).param("count", count).query(Long.class).single();
    }

    /**
     * Records that the relationship's status was just checked with its peer, and what went wrong, if anything.
     *
     * @param relationshipId the relationship
     * @param error what went wrong; null if nothing did
     */
    public void recordCheck(UUID relationshipId, @Nullable String error) {
        jdbc.sql("""
                INSERT INTO peering_outbound_state (relationship_id, last_checked_at, last_check_error) VALUES (:id, now(), :error)
                ON CONFLICT (relationship_id) DO UPDATE SET last_checked_at = now(), last_check_error = EXCLUDED.last_check_error
                """).param("id", relationshipId).param("error", error).update();
    }

    /**
     * The last status check of a relationship.
     *
     * @param relationshipId the relationship
     * @return the check
     */
    public LastCheck lastCheck(UUID relationshipId) {
        return jdbc.sql("SELECT last_checked_at, last_check_error FROM peering_outbound_state WHERE relationship_id = :id")
                .param("id", relationshipId).query((rs, _) -> new LastCheck(instant(rs, "last_checked_at"), rs.getString("last_check_error")))
                .optional().orElse(new LastCheck(null, null));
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
