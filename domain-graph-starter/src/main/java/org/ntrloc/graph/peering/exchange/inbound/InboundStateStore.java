/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;

/**
 * How receiving over each inbound relationship is going (peering_inbound_state, peering_inbound_applied): which
 * messages have been applied, so none is applied twice, and when anything last arrived.
 */
public class InboundStateStore {

    /**
     * How far a relationship's deliveries have been applied.
     *
     * @param lastAppliedSequence every message at or below this has been applied
     * @param lastReceivedAt when anything last arrived
     */
    public record InboundState(long lastAppliedSequence, @Nullable Instant lastReceivedAt) {
    }

    private static final String ID = "id";

    private final JdbcClient jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc runs the SQL
     */
    public InboundStateStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * How far a relationship's deliveries have been applied.
     *
     * @param id the relationship
     * @return its state; nothing applied if there's none
     */
    public InboundState of(UUID id) {
        return jdbc.sql("SELECT last_applied_sequence, last_received_at FROM peering_inbound_state WHERE inbound_id = :id").param(ID, id)
                .query((rs, _) -> {
                    OffsetDateTime received = rs.getObject("last_received_at", OffsetDateTime.class);
                    return new InboundState(rs.getLong("last_applied_sequence"), received == null ? null : received.toInstant());
                })
                .optional().orElse(new InboundState(0, null));
    }

    /**
     * Which of these messages have been applied over a relationship: everything at or below the mark, and those
     * recorded above it. Messages arrive out of sequence (those held at the source come later), so a mark alone can't
     * say.
     */
    Set<Long> appliedAmong(UUID id, Collection<Long> sequences) {
        if (sequences.isEmpty()) return Set.of();
        long mark = of(id).lastAppliedSequence();
        var applied = new HashSet<Long>();
        sequences.stream().filter(s -> s <= mark).forEach(applied::add);
        applied.addAll(jdbc.sql("SELECT sequence FROM peering_inbound_applied WHERE inbound_id = :id AND sequence IN (:sequences)")
                .param(ID, id).param("sequences", List.copyOf(sequences)).query(Long.class).list());
        return applied;
    }

    /**
     * Records a message as applied, in the transaction that applied it, so a message is never applied twice. The mark
     * moves up over whatever is now applied without a gap, and what it passes is forgotten; above a gap (a message still
     * held at the source), what's applied is kept until the gap fills.
     */
    void recordApplied(UUID id, long sequence) {
        jdbc.sql("INSERT INTO peering_inbound_state (inbound_id) VALUES (:id) ON CONFLICT DO NOTHING").param(ID, id).update();
        long mark = jdbc.sql("SELECT last_applied_sequence FROM peering_inbound_state WHERE inbound_id = :id FOR UPDATE").param(ID, id)
                .query(Long.class).single();
        if (sequence <= mark) return;
        if (sequence > mark + 1) {
            jdbc.sql("INSERT INTO peering_inbound_applied (inbound_id, sequence) VALUES (:id, :sequence) ON CONFLICT DO NOTHING")
                    .param(ID, id).param("sequence", sequence).update();
            recordReceived(id);
            return;
        }
        long moved = sequence;
        while (true) { // over what's recorded just above, a page at a time
            var next = jdbc.sql("SELECT sequence FROM peering_inbound_applied WHERE inbound_id = :id AND sequence > :from ORDER BY sequence LIMIT 500")
                    .param(ID, id).param("from", moved).query(Long.class).list();
            int i = 0;
            while (i < next.size() && next.get(i) == moved + 1) moved = next.get(i++);
            if (i < next.size() || next.size() < 500) break;
        }
        jdbc.sql("UPDATE peering_inbound_state SET last_applied_sequence = :mark, last_received_at = now() WHERE inbound_id = :id")
                .param(ID, id).param("mark", moved).update();
        jdbc.sql("DELETE FROM peering_inbound_applied WHERE inbound_id = :id AND sequence <= :mark").param(ID, id).param("mark", moved).update();
    }

    void recordReceived(UUID id) {
        jdbc.sql("""
                INSERT INTO peering_inbound_state (inbound_id, last_received_at) VALUES (:id, now())
                ON CONFLICT (inbound_id) DO UPDATE SET last_received_at = now()
                """).param(ID, id).update();
    }
}
