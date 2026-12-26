/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;

/** peering_outbox (V1_0_0_1__baseline.sql). */
public class PeeringOutboxStore {

    private static final String LATEST_BY_LINK = " AND l.origin_item_id = :link ORDER BY l.sequence_number DESC LIMIT 1";

    private static final String PARAM_RELATIONSHIP = "relationship";
    private static final String PARAM_ITEM_ID = "itemId";
    private static final String PAYLOAD = "payload";
    private static final String ORIGIN_TYPE_ID = "origin_type_id";
    private static final String REFUSAL = "refusal";

    /**
     * A message not yet applied at the target. deliverySequence: null until it's first sent; payload: a lent type's or
     * link type's definition, as JSON; attempts: how often it's been sent; nextAttemptAt: set once refused, when it may go
     * again (until then it, and what depends on it, waits).
     */
    record Pending(UUID id, @Nullable Long deliverySequence, Delivery.Kind kind, UUID originTypeId, @Nullable UUID originItemId,
                   @Nullable String payload, int attempts, @Nullable java.time.Instant nextAttemptAt, @Nullable Delivery.Reason refusal,
                   int refusals) {

        Pending(UUID id, @Nullable Long deliverySequence, Delivery.Kind kind, UUID originTypeId, @Nullable UUID originItemId,
                @Nullable String payload, int attempts, @Nullable java.time.Instant nextAttemptAt) {
            this(id, deliverySequence, kind, originTypeId, originItemId, payload, attempts, nextAttemptAt, null, 0);
        }

        Pending numbered(long sequence) {
            return new Pending(id, sequence, kind, originTypeId, originItemId, payload, attempts, nextAttemptAt, refusal, refusals);
        }

        /**
         * Whether it can go now: never refused, or refused and its time to go again has come. One refused definitely
         * has no such time: it's held until an admin tries it again.
         */
        boolean due(java.time.Instant now) {
            if (refusal == null) return nextAttemptAt == null || !nextAttemptAt.isAfter(now);
            return nextAttemptAt != null && !nextAttemptAt.isAfter(now);
        }
    }

    /**
     * A message the target refused and that hasn't gone since: for the problems it makes.
     *
     * @param id the message's queue entry
     * @param relationshipId the relationship
     * @param kind what it's about
     * @param originTypeId the type's id
     * @param originItemId the item's id, if it's about one
     * @param payload what it carries
     * @param reason why, as a code
     * @param text why, in words for an admin
     * @param refusals how many times it's been refused
     * @param failingSince when it was first refused
     */
    public record Refused(UUID id, UUID relationshipId, Delivery.Kind kind, UUID originTypeId, @Nullable UUID originItemId, @Nullable String payload,
                   Delivery.Reason reason, String text, int refusals, java.time.Instant failingSince) {
    }

    private final JdbcClient jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc runs the SQL
     */
    public PeeringOutboxStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Queues a message.
     *
     * @param relationshipId the relationship
     * @param kind what it's about
     * @param originTypeId the type's id
     * @param originItemId the item's id, if it's about one
     * @param payload what it carries, as JSON
     */
    public void enqueue(UUID relationshipId, Delivery.Kind kind, UUID originTypeId, @Nullable UUID originItemId, @Nullable String payload) {
        jdbc.sql("""
                INSERT INTO peering_outbox (relationship_id, kind, origin_type_id, origin_item_id, payload)
                VALUES (:relationship, :kind, :typeId, :itemId, :payload::jsonb)
                """)
                .param(PARAM_RELATIONSHIP, relationshipId).param("kind", kind.name()).param("typeId", originTypeId)
                .param(PARAM_ITEM_ID, originItemId).param(PAYLOAD, payload)
                .update();
    }

    /**  A copy's first arrival, which its ITEM_SETTLED will complete. */
    static final String ARRIVING = "{\"arriving\":true}";

    /**
     * Ends a copy's arrival group: queued after its ITEM_COPIED and what went with it (its file links, the derivations
     * of their files, its links), it goes once they've all arrived, and the target shows the copy then. It names the
     * group's files, so it waits for what's queued about them too.
     */
    void enqueueSettled(UUID relationshipId, UUID originTypeId, UUID originItemId) {
        jdbc.sql("""
                INSERT INTO peering_outbox (relationship_id, kind, origin_type_id, origin_item_id, payload)
                SELECT :relationship, 'ITEM_SETTLED', :typeId, :itemId,
                       jsonb_build_object('binaries', coalesce(jsonb_agg(DISTINCT o.payload->>'binaryId') FILTER (WHERE o.id IS NOT NULL), '[]'::jsonb))
                FROM (SELECT 1) one
                LEFT JOIN peering_outbox o ON o.relationship_id = :relationship AND o.kind = 'BINARY_LINKED' AND o.delivered_at IS NULL
                                          AND o.payload->>'itemId' = CAST(:itemId AS text)
                """).param(PARAM_RELATIONSHIP, relationshipId).param("typeId", originTypeId).param(PARAM_ITEM_ID, originItemId).update();
    }

    /**  What's been sent of a type over a relationship, by the last message about it. */
    enum Sent { PLACEHOLDER, MATERIALIZED, REFERENCED, WITHDRAWN }

    /**
     * How many changes are waiting to go over a relationship.
     *
     * @param relationshipId the relationship
     * @return how many
     */
    public long waiting(UUID relationshipId) {
        return jdbc.sql("SELECT count(*) FROM peering_outbox WHERE relationship_id = :id AND delivered_at IS NULL").param("id", relationshipId)
                .query(Long.class).single();
    }

    /**
     * The definition last sent of a type over a relationship: the payload of its last TYPE_LENT, TYPE_MATERIALIZED,
     * TYPE_REACHABLE or TYPE_REDEFINED. Empty if none was ever sent.
     */
    Optional<String> lastDefinition(UUID relationshipId, UUID typeId) {
        return jdbc.sql("""
                SELECT payload::text FROM peering_outbox WHERE relationship_id = :relationship AND origin_type_id = :type
                AND kind IN ('TYPE_LENT', 'TYPE_MATERIALIZED', 'TYPE_REACHABLE', 'TYPE_REDEFINED') ORDER BY sequence_number DESC LIMIT 1
                """).param(PARAM_RELATIONSHIP, relationshipId).param("type", typeId).query(String.class).optional();
    }

    /**
     * Each type's state over a relationship, as its last TYPE_LENT, TYPE_MATERIALIZED, TYPE_REACHABLE or TYPE_WITHDRAWN
     * left it: sent as placeholders, as copies, referenced (lent, or withdrawn to that), or withdrawn. A type never
     * lent isn't there.
     */
    java.util.Map<UUID, Sent> typeStates(UUID relationshipId) {
        java.util.Map<UUID, Sent> states = new java.util.HashMap<>();
        jdbc.sql("""
                SELECT DISTINCT ON (origin_type_id) origin_type_id, kind, payload->>'keptAs' AS kept_as FROM peering_outbox
                WHERE relationship_id = :relationship AND kind IN ('TYPE_LENT', 'TYPE_MATERIALIZED', 'TYPE_REACHABLE', 'TYPE_WITHDRAWN')
                ORDER BY origin_type_id, sequence_number DESC
                """).param(PARAM_RELATIONSHIP, relationshipId).query((rs, _) -> {
                    String kind = rs.getString("kind");
                    Sent sent = switch (kind) {
                        case "TYPE_LENT" -> Sent.PLACEHOLDER;
                        case "TYPE_MATERIALIZED" -> Sent.MATERIALIZED;
                        case "TYPE_REACHABLE" -> Sent.REFERENCED;
                        default -> rs.getString("kept_as") != null ? Sent.REFERENCED : Sent.WITHDRAWN;
                    };
                    states.put(rs.getObject(ORIGIN_TYPE_ID, UUID.class), sent);
                    return null;
                }).list();
        return states;
    }

    /** The types whose items go over a relationship now, and how: as placeholders or as copies, not withdrawn since. */
    java.util.Map<UUID, Sent> lentTypes(UUID relationshipId) {
        java.util.Map<UUID, Sent> lent = new java.util.HashMap<>();
        typeStates(relationshipId).forEach((type, sent) -> {
            if (sent == Sent.PLACEHOLDER || sent == Sent.MATERIALIZED) lent.put(type, sent);
        });
        return lent;
    }

    /** The link types lent over a relationship (by their ids). */
    Set<UUID> lentLinkTypes(UUID relationshipId) {
        return queued(relationshipId, Delivery.Kind.LINK_TYPE_LENT);
    }

    private Set<UUID> queued(UUID relationshipId, Delivery.Kind kind) {
        return Set.copyOf(jdbc.sql("SELECT DISTINCT origin_type_id FROM peering_outbox WHERE relationship_id = :relationship AND kind = :kind")
                .param(PARAM_RELATIONSHIP, relationshipId).param("kind", kind.name()).query(UUID.class).list());
    }

    /**
     * The items sent (or queued to be) over a relationship since their type was last lent as placeholders or copies: a
     * type withdrawn and lent again has its proxies made anew.
     */
    Set<UUID> sentItems(UUID relationshipId) {
        return Set.copyOf(jdbc.sql("""
                SELECT o.origin_item_id FROM peering_outbox o WHERE o.relationship_id = :relationship AND o.kind IN ('ITEM_CREATED', 'ITEM_COPIED')
                AND o.sequence_number > (SELECT max(t.sequence_number) FROM peering_outbox t WHERE t.relationship_id = :relationship
                                         AND t.kind IN ('TYPE_LENT', 'TYPE_MATERIALIZED') AND t.origin_type_id = o.origin_type_id)
                """).param(PARAM_RELATIONSHIP, relationshipId).query(UUID.class).list());
    }

    /**  A link's two ends at the source, as queued with its LINK_MADE; names are read when it's sent. */
    record LinkEnds(UUID itemA, UUID perspectiveA, UUID itemB, UUID perspectiveB) {
    }

    void enqueueLink(UUID relationshipId, UUID linkTypeId, UUID linkId, LinkEnds ends) {
        enqueue(relationshipId, Delivery.Kind.LINK_MADE, linkTypeId, linkId,
                "{\"itemA\":\"%s\",\"perspectiveA\":\"%s\",\"itemB\":\"%s\",\"perspectiveB\":\"%s\"}".formatted(ends.itemA(), ends.perspectiveA(), ends.itemB(), ends.perspectiveB()));
    }

    /**
     * A link is held at the target while its last LINK_MADE came after both its ends were last sent (an end sent anew,
     * its type lent again, was made anew, without its links) and no LINK_REMOVED has followed it.
     */
    private static final String SENT_LINKS = """
            SELECT l.origin_item_id, l.origin_type_id FROM peering_outbox l WHERE l.relationship_id = :relationship AND l.kind = 'LINK_MADE'
            AND l.sequence_number > ALL (SELECT i.sequence_number FROM peering_outbox i WHERE i.relationship_id = :relationship
                                         AND i.kind IN ('ITEM_CREATED', 'ITEM_COPIED')
                                         AND i.origin_item_id IN ((l.payload->>'itemA')::uuid, (l.payload->>'itemB')::uuid))
            AND NOT EXISTS (SELECT 1 FROM peering_outbox r WHERE r.relationship_id = :relationship AND r.kind = 'LINK_REMOVED'
                            AND r.origin_item_id = l.origin_item_id AND r.sequence_number > l.sequence_number)
            """;

    /** The links held at the target over a relationship (by their ids at the source). */
    Set<UUID> sentLinks(UUID relationshipId) {
        return Set.copyOf(jdbc.sql(SENT_LINKS).param(PARAM_RELATIONSHIP, relationshipId).query((rs, _) -> rs.getObject(1, UUID.class)).list());
    }

    /** The type of a link held at the target over a relationship, if it is: only then does its removal need reporting. */
    Optional<UUID> typeOfSentLink(UUID relationshipId, UUID linkId) {
        return jdbc.sql(SENT_LINKS + LATEST_BY_LINK)
                .param(PARAM_RELATIONSHIP, relationshipId).param("link", linkId).query((rs, _) -> rs.getObject(2, UUID.class)).optional();
    }

    void enqueueBinaryLink(UUID relationshipId, UUID itemTypeId, UUID linkId, UUID itemId, UUID perspectiveId, UUID binaryId) {
        enqueue(relationshipId, Delivery.Kind.BINARY_LINKED, itemTypeId, linkId,
                "{\"itemId\":\"%s\",\"perspectiveId\":\"%s\",\"binaryId\":\"%s\"}".formatted(itemId, perspectiveId, binaryId));
    }

    /**  A copy's binary link as queued: the copy, its binary link, the binary. */
    record BinaryLinkEnds(UUID itemId, UUID perspectiveId, UUID binaryId) {
    }

    /**
     * A binary link is held at the target while its last BINARY_LINKED came after its copy was last sent and no
     * BINARY_UNLINKED has followed it.
     */
    private static final String SENT_BINARY_LINKS = """
            SELECT l.origin_item_id, l.origin_type_id FROM peering_outbox l WHERE l.relationship_id = :relationship AND l.kind = 'BINARY_LINKED'
            AND l.sequence_number > ALL (SELECT i.sequence_number FROM peering_outbox i WHERE i.relationship_id = :relationship
                                         AND i.kind IN ('ITEM_CREATED', 'ITEM_COPIED') AND i.origin_item_id = (l.payload->>'itemId')::uuid)
            AND NOT EXISTS (SELECT 1 FROM peering_outbox r WHERE r.relationship_id = :relationship AND r.kind = 'BINARY_UNLINKED'
                            AND r.origin_item_id = l.origin_item_id AND r.sequence_number > l.sequence_number)
            """;

    /** The binary links held at the target over a relationship (by their ids at the source). */
    Set<UUID> sentBinaryLinks(UUID relationshipId) {
        return Set.copyOf(jdbc.sql(SENT_BINARY_LINKS).param(PARAM_RELATIONSHIP, relationshipId).query((rs, _) -> rs.getObject(1, UUID.class)).list());
    }

    /** The copy's type of a binary link held at the target, if it is: only then does its removal need reporting. */
    Optional<UUID> typeOfSentBinaryLink(UUID relationshipId, UUID linkId) {
        return jdbc.sql(SENT_BINARY_LINKS + LATEST_BY_LINK)
                .param(PARAM_RELATIONSHIP, relationshipId).param("link", linkId).query((rs, _) -> rs.getObject(2, UUID.class)).optional();
    }

    /**
     * A copy's type through which a binary is held at the target, if it is: held by a copy, or linked to such a binary.
     * Only then do its description and its links need sending.
     */
    Optional<UUID> typeHoldingBinary(UUID relationshipId, UUID binaryId) {
        return jdbc.sql(SENT_BINARY_LINKS + " AND (l.payload->>'binaryId')::uuid = :binary ORDER BY l.sequence_number DESC LIMIT 1")
                .param(PARAM_RELATIONSHIP, relationshipId).param("binary", binaryId).query((rs, _) -> rs.getObject(2, UUID.class)).optional()
                .or(() -> jdbc.sql(SENT_DERIVATIONS + " AND :binary IN ((l.payload->>'binaryA')::uuid, (l.payload->>'binaryB')::uuid) ORDER BY l.sequence_number DESC LIMIT 1")
                        .param(PARAM_RELATIONSHIP, relationshipId).param("binary", binaryId).query((rs, _) -> rs.getObject(2, UUID.class)).optional());
    }

    void enqueueDerivation(UUID relationshipId, UUID typeId, UUID linkId, UUID binaryA, UUID binaryB) {
        enqueue(relationshipId, Delivery.Kind.DERIVED_LINKED, typeId, linkId,
                "{\"binaryA\":\"%s\",\"binaryB\":\"%s\"}".formatted(binaryA, binaryB));
    }

    /**  A link between two binaries as queued. */
    record DerivationEnds(UUID binaryA, UUID binaryB) {
    }

    /**
     * A link between binaries is held at the target once sent, until it's unlinked: binaries and their links stay when
     * a copy goes, as content does.
     */
    private static final String SENT_DERIVATIONS = """
            SELECT l.origin_item_id, l.origin_type_id FROM peering_outbox l WHERE l.relationship_id = :relationship AND l.kind = 'DERIVED_LINKED'
            AND NOT EXISTS (SELECT 1 FROM peering_outbox r WHERE r.relationship_id = :relationship AND r.kind = 'DERIVED_UNLINKED'
                            AND r.origin_item_id = l.origin_item_id AND r.sequence_number > l.sequence_number)
            """;

    Set<UUID> sentDerivations(UUID relationshipId) {
        return Set.copyOf(jdbc.sql(SENT_DERIVATIONS).param(PARAM_RELATIONSHIP, relationshipId).query((rs, _) -> rs.getObject(1, UUID.class)).list());
    }

    Optional<UUID> typeOfSentDerivation(UUID relationshipId, UUID linkId) {
        return jdbc.sql(SENT_DERIVATIONS + LATEST_BY_LINK)
                .param(PARAM_RELATIONSHIP, relationshipId).param("link", linkId).query((rs, _) -> rs.getObject(2, UUID.class)).optional();
    }

    /** The type of an item sent over a relationship, if it was: only then does its deletion need reporting. */
    @Nullable UUID typeOfSent(UUID relationshipId, UUID originItemId) {
        return jdbc.sql("""
                SELECT origin_type_id FROM peering_outbox WHERE relationship_id = :relationship AND origin_item_id = :itemId
                AND kind IN ('ITEM_CREATED', 'ITEM_COPIED') LIMIT 1
                """).param(PARAM_RELATIONSHIP, relationshipId).param(PARAM_ITEM_ID, originItemId).query(UUID.class).optional().orElse(null);
    }

    /**
     * In the order they happened, which is what "earlier" means when the dispatcher works out what waits for what (an
     * item's delete can't go before its create). Locked for the caller's transaction.
     */
    List<Pending> lockPending(UUID relationshipId, int limit) {
        return jdbc.sql("""
                SELECT id, delivery_sequence, kind, origin_type_id, origin_item_id, payload::text AS payload, attempts, next_attempt_at,
                       refusal, refusals
                FROM peering_outbox WHERE relationship_id = :relationship AND delivered_at IS NULL
                ORDER BY sequence_number
                LIMIT :limit FOR UPDATE SKIP LOCKED
                """)
                .param(PARAM_RELATIONSHIP, relationshipId).param("limit", limit)
                .query((rs, _) -> new Pending(rs.getObject("id", UUID.class), (Long) rs.getObject("delivery_sequence"),
                        Delivery.Kind.valueOf(rs.getString("kind")), rs.getObject(ORIGIN_TYPE_ID, UUID.class),
                        rs.getObject("origin_item_id", UUID.class), rs.getString(PAYLOAD), rs.getInt("attempts"),
                        rs.getObject("next_attempt_at", java.time.OffsetDateTime.class) == null ? null
                                : rs.getObject("next_attempt_at", java.time.OffsetDateTime.class).toInstant(),
                        rs.getString(REFUSAL) == null ? null : Delivery.Reason.valueOf(rs.getString(REFUSAL)), rs.getInt("refusals")))
                .list();
    }

    void assignDeliverySequence(UUID id, long sequence) {
        jdbc.sql("UPDATE peering_outbox SET delivery_sequence = :sequence WHERE id = :id").param("id", id).param("sequence", sequence).update();
    }

    void markDelivered(Collection<UUID> ids) {
        jdbc.sql("""
                UPDATE peering_outbox SET delivered_at = now(), attempts = attempts + 1, last_error = NULL, refusal = NULL, next_attempt_at = NULL,
                    failing_since = NULL, refusals = 0
                WHERE id IN (:ids)
                """).param("ids", List.copyOf(ids)).update();
    }

    /** A message the target didn't apply: why, and when to send it again; none, if it's held until an admin tries again. */
    void markRefused(UUID id, Delivery.Reason reason, String text, @Nullable java.time.Instant nextAttemptAt) {
        jdbc.sql("""
                UPDATE peering_outbox SET attempts = attempts + 1, refusal = :reason, last_error = :text, next_attempt_at = :next,
                    refusals = refusals + 1, failing_since = coalesce(failing_since, now())
                WHERE id = :id
                """).param("id", id).param("reason", reason.name()).param("text", text)
                .param("next", nextAttemptAt == null ? null : java.time.OffsetDateTime.ofInstant(nextAttemptAt, java.time.ZoneOffset.UTC)).update();
    }

    /**
     * Every refused message not sent since, over every relationship, oldest first.
     *
     * @return the messages
     */
    public List<Refused> refused() {
        return jdbc.sql("""
                SELECT id, relationship_id, kind, origin_type_id, origin_item_id, payload::text AS payload, refusal, last_error, refusals,
                       failing_since
                FROM peering_outbox WHERE delivered_at IS NULL AND refusal IS NOT NULL ORDER BY sequence_number
                """).query((rs, _) -> new Refused(rs.getObject("id", UUID.class), rs.getObject("relationship_id", UUID.class),
                Delivery.Kind.valueOf(rs.getString("kind")), rs.getObject(ORIGIN_TYPE_ID, UUID.class), rs.getObject("origin_item_id", UUID.class),
                rs.getString(PAYLOAD), Delivery.Reason.valueOf(rs.getString(REFUSAL)), String.valueOf(rs.getString("last_error")),
                rs.getInt("refusals"), rs.getObject("failing_since", java.time.OffsetDateTime.class).toInstant())).list();
    }

    /**
     * An admin's Try again: the messages go at the next pass as if never refused, and are refused again if the cause stands.
     *
     * @param ids the messages' queue entries
     */
    public void retry(Collection<UUID> ids) {
        if (ids.isEmpty()) return;
        jdbc.sql("""
                UPDATE peering_outbox SET refusal = NULL, next_attempt_at = NULL, failing_since = NULL, refusals = 0
                WHERE id IN (:ids) AND delivered_at IS NULL
                """).param("ids", List.copyOf(ids)).update();
    }

    /**
     * Changes waiting to go over a relationship, by the type they're about (an item's, a link's, a binary's item's).
     *
     * @param relationshipId the relationship
     * @return how many, by type
     */
    public java.util.Map<UUID, Long> waitingByType(UUID relationshipId) {
        java.util.Map<UUID, Long> waiting = new java.util.HashMap<>();
        jdbc.sql("SELECT origin_type_id, count(*) AS n FROM peering_outbox WHERE relationship_id = :id AND delivered_at IS NULL GROUP BY origin_type_id")
                .param("id", relationshipId).query((rs, _) -> waiting.put(rs.getObject(ORIGIN_TYPE_ID, UUID.class), rs.getLong("n"))).list();
        return waiting;
    }

    void markFailed(Collection<UUID> ids, String error) {
        jdbc.sql("UPDATE peering_outbox SET attempts = attempts + 1, last_error = :error WHERE id IN (:ids)")
                .param("ids", List.copyOf(ids)).param("error", error).update();
    }

    /** Takes the relationship's delivery lock for the caller's transaction: one delivery in flight per relationship, cluster-wide. */
    boolean tryLockRelationship(UUID relationshipId) {
        return jdbc.sql("SELECT pg_try_advisory_xact_lock(hashtext(:key))")
                .param("key", "ntrloc-peering:" + relationshipId)
                .query(Boolean.class).single();
    }
}
