/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;

/**
 * Files' bytes to send, as units of their own: queued with the change that needs them, sent as soon as they can be,
 * apart from it; the change waits for them. Bytes are immutable and identified by their hash, so they have no order,
 * but one: a rendition's go after its original's, as the target records the one against the other. Claimed by a node
 * while it sends them, for a while, so another can take them if it goes.
 */
public class PeeringContentOutboxStore {

    /** How long a claim lasts: longer than any upload is let take. */
    static final Duration CLAIM_LASTS = Duration.ofMinutes(45);

    record Unit(UUID id, UUID relationshipId, UUID binaryId, UUID originTypeId, @Nullable UUID originItemId, long length, int refusals) {
    }

    private final JdbcClient jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc runs the SQL
     */
    public PeeringContentOutboxStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Queues a binary's bytes for a relationship, unless they're queued or sent already. */
    void enqueue(UUID relationshipId, UUID binaryId, UUID originTypeId, @Nullable UUID originItemId) {
        jdbc.sql("""
                INSERT INTO peering_content_outbox (relationship_id, binary_id, origin_type_id, origin_item_id, length, made_from)
                SELECT :relationship, :binary, :type, :item, coalesce(b.length, 0), b.made_from
                FROM (SELECT 1) one LEFT JOIN register_binary b ON b.id = :binary
                ON CONFLICT (relationship_id, binary_id) DO NOTHING
                """).param("relationship", relationshipId).param("binary", binaryId).param("type", originTypeId).param("item", originItemId).update();
    }

    /** The binaries over a relationship whose bytes haven't gone yet: what needs them waits. */
    Set<UUID> unsent(UUID relationshipId) {
        return Set.copyOf(jdbc.sql("SELECT binary_id FROM peering_content_outbox WHERE relationship_id = :id AND sent_at IS NULL")
                .param("id", relationshipId).query(UUID.class).list());
    }

    /**
     * Claims the next file that can go over a relationship, if any: not sent, not claimed, not held, its time come, and,
     * for a rendition, its original's bytes gone. Small only, when that's all there's a slot for.
     */
    Optional<Unit> claim(UUID relationshipId, boolean smallOnly, long smallBelow) {
        return jdbc.sql("""
                UPDATE peering_content_outbox SET claimed_until = now() + make_interval(secs => :claim), attempts = attempts + 1
                WHERE id = (SELECT c.id FROM peering_content_outbox c
                            WHERE c.relationship_id = :relationship AND c.sent_at IS NULL
                              AND (c.claimed_until IS NULL OR c.claimed_until < now())
                              AND (c.refusal IS NULL OR c.next_attempt_at <= now())
                              AND (NOT :smallOnly OR c.length < :small)
                              AND (c.made_from IS NULL OR NOT EXISTS (SELECT 1 FROM peering_content_outbox o
                                   WHERE o.relationship_id = c.relationship_id AND o.binary_id = c.made_from AND o.sent_at IS NULL))
                            ORDER BY c.created_at LIMIT 1 FOR UPDATE SKIP LOCKED)
                RETURNING id, relationship_id, binary_id, origin_type_id, origin_item_id, length, refusals
                """).param("claim", CLAIM_LASTS.toSeconds()).param("relationship", relationshipId).param("smallOnly", smallOnly).param("small", smallBelow)
                .query((rs, _) -> new Unit(rs.getObject("id", UUID.class), rs.getObject("relationship_id", UUID.class),
                        rs.getObject("binary_id", UUID.class), rs.getObject("origin_type_id", UUID.class), rs.getObject("origin_item_id", UUID.class),
                        rs.getLong("length"), rs.getInt("refusals"))).optional();
    }

    void sent(UUID id) {
        jdbc.sql("""
                UPDATE peering_content_outbox SET sent_at = now(), claimed_until = NULL, refusal = NULL, last_error = NULL, next_attempt_at = NULL,
                    failing_since = NULL, refusals = 0
                WHERE id = :id
                """).param("id", id).update();
    }

    /** Not sent, for a reason that isn't the file's (the peer can't be reached): free to go again, nothing counted. */
    void release(UUID id) {
        jdbc.sql("UPDATE peering_content_outbox SET claimed_until = NULL WHERE id = :id").param("id", id).update();
    }

    /**
     * Refused or failed: why, and when to try again; none, if it's held until an admin tries again.
     *
     * @param id the file's queue entry
     * @param reason why, as a code
     * @param text why, in words for an admin
     * @param nextAttemptAt when to try again; null to hold it
     */
    public void refused(UUID id, Delivery.Reason reason, String text, @Nullable Instant nextAttemptAt) {
        jdbc.sql("""
                UPDATE peering_content_outbox SET claimed_until = NULL, refusal = :reason, last_error = :text, next_attempt_at = :next,
                    refusals = refusals + 1, failing_since = coalesce(failing_since, now())
                WHERE id = :id
                """).param("id", id).param("reason", reason.name()).param("text", text)
                .param("next", nextAttemptAt == null ? null : OffsetDateTime.ofInstant(nextAttemptAt, ZoneOffset.UTC)).update();
    }

    /**
     * Every file refused or failing and not sent since, as the problems see refused messages (a file link, about its item).
     *
     * @return the files
     */
    public List<PeeringOutboxStore.Refused> refused() {
        return jdbc.sql("""
                SELECT id, relationship_id, origin_type_id, origin_item_id, refusal, last_error, refusals, failing_since
                FROM peering_content_outbox WHERE sent_at IS NULL AND refusal IS NOT NULL ORDER BY created_at
                """).query((rs, _) -> {
            UUID item = rs.getObject("origin_item_id", UUID.class);
            return new PeeringOutboxStore.Refused(rs.getObject("id", UUID.class), rs.getObject("relationship_id", UUID.class), Delivery.Kind.BINARY_LINKED,
                    rs.getObject("origin_type_id", UUID.class), null, item == null ? null : "{\"itemId\":\"" + item + "\"}",
                    Delivery.Reason.valueOf(rs.getString("refusal")), String.valueOf(rs.getString("last_error")), rs.getInt("refusals"),
                    rs.getObject("failing_since", OffsetDateTime.class).toInstant());
        }).list();
    }

    /**
     * An admin's Try again.
     *
     * @param ids the files' queue entries
     */
    public void retry(Collection<UUID> ids) {
        if (ids.isEmpty()) return;
        jdbc.sql("""
                UPDATE peering_content_outbox SET refusal = NULL, next_attempt_at = NULL, failing_since = NULL, refusals = 0
                WHERE id IN (:ids) AND sent_at IS NULL
                """).param("ids", List.copyOf(ids)).update();
    }

    /** How many files are waiting to go over a relationship. */
    long waiting(UUID relationshipId) {
        return jdbc.sql("SELECT count(*) FROM peering_content_outbox WHERE relationship_id = :id AND sent_at IS NULL").param("id", relationshipId)
                .query(Long.class).single();
    }
}
