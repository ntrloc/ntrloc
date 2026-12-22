package org.ntrloc.graph.peering;

import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.ntrloc.graph.security.secret.SecretStore;
import org.springframework.lang.Nullable;

// peering_outbound and peering_inbound (V1_0_0_1__baseline.sql).
class PeeringRelationshipStore {

    private static final String PARAM_LENDS = "lends";
    private static final String PARAM_FINGERPRINT = "fingerprint";
    private static final String PARAM_STATUS = "status";
    private static final String PARAM_CHANGE_ID = "changeId";

    enum OutboundStatus {
        REQUESTED, ACCEPTED, REJECTED, REVOKED;

        /** Rejected and revoked are final: a relationship never comes back from them (asking again makes a new one). */
        boolean finished() {
            return this == REJECTED || this == REVOKED;
        }
    }

    enum InboundStatus {
        PENDING, ACCEPTED, REJECTED, REVOKED;

        boolean finished() {
            return this == REJECTED || this == REVOKED;
        }
    }

    enum ProposalStatus { PENDING, ACCEPTED, DECLINED }

    /**
     * A change to what a relationship lends (§11.13): the grants proposed, whole, and how the proposal stands. by: who
     * proposed it (outbound) or decided it (inbound), by name. decidedAt: when it was accepted or declined, if it was
     * (outbound: when this domain learned so).
     */
    record Proposal(UUID id, List<Delivery.Lend> lends, ProposalStatus status, Instant proposedAt, @Nullable String by,
                    @Nullable Instant decidedAt) {
    }

    /**
     * A relationship this domain sends over. privateKeySecretId: its private key (PKCS#8 DER, base64), kept as a secret
     * (privateKey reads it) -- never leaves this domain; null once finished.
     */
    record Outbound(UUID relationshipId, String targetUrl, String targetName, @Nullable UUID privateKeySecretId, String fingerprint,
                    OutboundStatus status, Instant requestedAt, @Nullable String requestedByName, Instant statusChangedAt,
                    @Nullable Instant lastCheckedAt, @Nullable String lastCheckError,
                    boolean lookupsOffered, @Nullable String targetPublicKey, @Nullable String targetFingerprint,
                    @Nullable List<Delivery.Lend> lends, @Nullable Proposal proposal, @Nullable Boolean targetHoldsCopies) {

        /** Whether the target may look up what's sent: offered, the target took it up, and the relationship stands. */
        boolean answersLookups() {
            return lookupsOffered && targetPublicKey != null && status == OutboundStatus.ACCEPTED;
        }
    }

    /** A relationship this domain receives over. */
    record Inbound(UUID id, String requesterName, String publicKey, String fingerprint, InboundStatus status, Instant requestedAt,
                   @Nullable Instant decidedAt, @Nullable UUID decidedBy, @Nullable String decidedByName, long lastAppliedSequence,
                   @Nullable Instant lastReceivedAt, @Nullable String sourceUrl, boolean lookupsOffered,
                   @Nullable UUID targetPrivateKeySecretId, @Nullable String targetFingerprint, @Nullable List<Delivery.Lend> lends,
                   @Nullable Proposal proposal) {

        /** Whether this domain may look up what's received: offered, and the relationship stands. */
        boolean mayLookUp() {
            return lookupsOffered && targetPrivateKeySecretId != null && sourceUrl != null && status == InboundStatus.ACCEPTED;
        }
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcClient jdbc;
    private final SecretStore secrets;

    PeeringRelationshipStore(JdbcClient jdbc, SecretStore secrets) {
        this.jdbc = jdbc;
        this.secrets = secrets;
    }

    /** Whether relationships' private keys can be kept: not without graph.security.secret-key. */
    boolean canKeepKeys() {
        return secrets.canKeep();
    }

    /** This domain's private key for a relationship it sends over; null once finished. */
    @Nullable String privateKey(Outbound relationship) {
        return relationship.privateKeySecretId() == null ? null : secrets.read(relationship.privateKeySecretId());
    }

    /** The key this domain signs with as target of a relationship it receives over. */
    @Nullable String targetPrivateKey(Inbound relationship) {
        return relationship.targetPrivateKeySecretId() == null ? null : secrets.read(relationship.targetPrivateKeySecretId());
    }

    private static @Nullable String lendsJson(@Nullable List<Delivery.Lend> lends) {
        return lends == null ? null : JSON.writeValueAsString(lends);
    }

    private static @Nullable List<Delivery.Lend> lends(@Nullable String json) {
        return json == null ? null : List.of(JSON.readValue(json, Delivery.Lend[].class));
    }

    // ---- outbound

    /** A relationship this domain asked for, as the target answered: this domain's keys for it, and the target's. */
    record NewOutbound(UUID relationshipId, String targetUrl, String targetName, String privateKey, String publicKey, String fingerprint,
                       OutboundStatus status, UUID requestedBy, boolean lookupsOffered, @Nullable String targetPublicKey,
                       @Nullable String targetFingerprint, List<Delivery.Lend> lends) {
    }

    /** Records it, keeping its private key as a secret. Needs the caller's transaction. */
    void insertOutbound(NewOutbound o) {
        UUID privateKey = secrets.keep(o.privateKey());
        jdbc.sql("""
                INSERT INTO peering_outbound (relationship_id, target_url, target_name, private_key_secret_id, public_key, fingerprint, status, requested_by,
                                              lookups_offered, target_public_key, target_fingerprint, lends)
                VALUES (:id, :url, :name, :privateKey, :publicKey, :fingerprint, :status, :by, :lookups, :targetKey, :targetFingerprint, :lends::jsonb)
                """)
                .param(PARAM_LENDS, lendsJson(o.lends()))
                .param("id", o.relationshipId()).param("url", o.targetUrl()).param("name", o.targetName()).param("privateKey", privateKey)
                .param("publicKey", o.publicKey()).param(PARAM_FINGERPRINT, o.fingerprint()).param(PARAM_STATUS, o.status().name())
                .param("by", o.requestedBy()).param("lookups", o.lookupsOffered()).param("targetKey", o.targetPublicKey())
                .param("targetFingerprint", o.targetFingerprint())
                .update();
    }

    private static final String OUTBOUND_SELECT = """
            SELECT o.*, u.display_name AS requested_by_name, p.display_name AS proposal_by_name FROM peering_outbound o
            LEFT JOIN security_user u ON u.id = o.requested_by LEFT JOIN security_user p ON p.id = o.proposed_by
            """;

    List<Outbound> outbound() {
        return jdbc.sql(OUTBOUND_SELECT + " ORDER BY o.requested_at").query(PeeringRelationshipStore::mapOutbound).list();
    }

    List<Outbound> outbound(OutboundStatus status) {
        return jdbc.sql(OUTBOUND_SELECT + " WHERE o.status = :status ORDER BY o.requested_at")
                .param(PARAM_STATUS, status.name()).query(PeeringRelationshipStore::mapOutbound).list();
    }

    Optional<Outbound> outbound(UUID relationshipId) {
        return jdbc.sql(OUTBOUND_SELECT + " WHERE o.relationship_id = :id")
                .param("id", relationshipId).query(PeeringRelationshipStore::mapOutbound).optional();
    }

    /** Records a status check's outcome; true if the status changed. */
    boolean recordCheck(UUID relationshipId, @Nullable OutboundStatus status, @Nullable String error) {
        int changed = status == null ? 0 : jdbc.sql("""
                UPDATE peering_outbound SET status = :status, status_changed_at = now()
                WHERE relationship_id = :id AND status <> :status
                """).param("id", relationshipId).param(PARAM_STATUS, status.name()).update();
        jdbc.sql("UPDATE peering_outbound SET last_checked_at = now(), last_check_error = :error WHERE relationship_id = :id")
                .param("id", relationshipId).param("error", error).update();
        return changed > 0;
    }

    /** What the target said, in a signed answer, of whether it can hold copies; null (it didn't say) changes nothing. */
    void recordHoldsCopies(UUID relationshipId, @Nullable Boolean holdsCopies) {
        if (holdsCopies == null) return;
        jdbc.sql("UPDATE peering_outbound SET target_holds_copies = :holds WHERE relationship_id = :id")
                .param("id", relationshipId).param("holds", holdsCopies).update();
    }

    /**
     * Ends this domain's side of a finished relationship: the private key goes (nothing can be signed with it again),
     * and with it everything queued or sent over it. Needs the caller's transaction.
     */
    void finishOutbound(UUID relationshipId) {
        jdbc.sql("DELETE FROM peering_outbox WHERE relationship_id = :id").param("id", relationshipId).update();
        Optional<UUID> privateKey = jdbc.sql("SELECT private_key_secret_id FROM peering_outbound WHERE relationship_id = :id FOR UPDATE")
                .param("id", relationshipId).query(UUID.class).optional();
        jdbc.sql("UPDATE peering_outbound SET private_key_secret_id = NULL WHERE relationship_id = :id").param("id", relationshipId).update();
        privateKey.ifPresent(secrets::remove);
    }

    /** Finished relationships this domain still holds a key or queue for: cleanup that didn't complete. */
    List<UUID> unfinishedCleanups() {
        return jdbc.sql("""
                SELECT relationship_id FROM peering_outbound o WHERE status IN ('REJECTED', 'REVOKED')
                AND (private_key_secret_id IS NOT NULL OR EXISTS (SELECT 1 FROM peering_outbox b WHERE b.relationship_id = o.relationship_id))
                """).query(UUID.class).list();
    }

    List<Inbound> inbound(InboundStatus status) {
        return jdbc.sql(INBOUND_SELECT + " WHERE i.status = :status ORDER BY i.requested_at")
                .param(PARAM_STATUS, status.name()).query(PeeringRelationshipStore::mapInbound).list();
    }

    /** Hands out the next count delivery sequence numbers over a relationship; the first is returned. */
    long takeDeliverySequences(UUID relationshipId, int count) {
        return jdbc.sql("""
                UPDATE peering_outbound SET last_delivery_sequence = last_delivery_sequence + :count
                WHERE relationship_id = :id RETURNING last_delivery_sequence - :count + 1
                """).param("id", relationshipId).param("count", count).query(Long.class).single();
    }

    private static Outbound mapOutbound(ResultSet rs, int row) throws SQLException {
        return new Outbound(rs.getObject("relationship_id", UUID.class), rs.getString("target_url"), rs.getString("target_name"),
                rs.getObject("private_key_secret_id", UUID.class), rs.getString(PARAM_FINGERPRINT), OutboundStatus.valueOf(rs.getString(PARAM_STATUS)),
                instant(rs, "requested_at"), rs.getString("requested_by_name"), instant(rs, "status_changed_at"),
                instant(rs, "last_checked_at"), rs.getString("last_check_error"), rs.getBoolean("lookups_offered"),
                rs.getString("target_public_key"), rs.getString("target_fingerprint"), lends(rs.getString(PARAM_LENDS)), proposal(rs),
                rs.getObject("target_holds_copies", Boolean.class));
    }

    private static @Nullable Proposal proposal(ResultSet rs) throws SQLException {
        UUID id = rs.getObject("proposal_id", UUID.class);
        if (id == null) return null;
        return new Proposal(id, lends(rs.getString("proposed_lends")), ProposalStatus.valueOf(rs.getString("proposal_status")),
                instant(rs, "proposed_at"), rs.getString("proposal_by_name"), instant(rs, "proposal_decided_at"));
    }

    // ---- what changed here because of what arrived (§9.8)

    /** A change made here because of what arrived over an inbound relationship, in plain words, as it was made. */
    record ChangeHere(Instant changedAt, String description) {
    }

    void recordChanges(UUID relationshipId, List<String> descriptions) {
        descriptions.forEach(d -> jdbc.sql("INSERT INTO peering_inbound_change (relationship_id, description) VALUES (:id, :d)")
                .param("id", relationshipId).param("d", d).update());
    }

    /** The latest changes made here because of what arrived over a relationship, newest first. */
    List<ChangeHere> changesHere(UUID relationshipId, int limit) {
        return jdbc.sql("""
                SELECT changed_at, description FROM peering_inbound_change WHERE relationship_id = :id ORDER BY changed_at DESC, id DESC LIMIT :limit
                """).param("id", relationshipId).param("limit", limit)
                .query((rs, _) -> new ChangeHere(rs.getTimestamp("changed_at").toInstant(), rs.getString("description"))).list();
    }

    // ---- changes (§11.13)

    /** Records a change this domain proposed, replacing any before it. */
    void propose(UUID relationshipId, UUID changeId, List<Delivery.Lend> lends, UUID by) {
        jdbc.sql("""
                UPDATE peering_outbound SET proposal_id = :changeId, proposed_lends = :lends::jsonb, proposal_status = 'PENDING',
                       proposed_at = now(), proposed_by = :by, proposal_decided_at = NULL
                WHERE relationship_id = :id
                """).param("id", relationshipId).param(PARAM_CHANGE_ID, changeId).param(PARAM_LENDS, lendsJson(lends)).param("by", by).update();
    }

    /**
     * The target accepted the change: its grants are the relationship's now. False if it wasn't the change pending (one
     * proposed since, or already applied). Joins the caller's transaction.
     */
    boolean changeAccepted(UUID relationshipId, UUID changeId) {
        return jdbc.sql("""
                UPDATE peering_outbound SET lends = proposed_lends, proposal_status = 'ACCEPTED', proposal_decided_at = now()
                WHERE relationship_id = :id AND proposal_id = :changeId AND proposal_status = 'PENDING'
                """).param("id", relationshipId).param(PARAM_CHANGE_ID, changeId).update() > 0;
    }

    void changeDeclined(UUID relationshipId, UUID changeId) {
        jdbc.sql("""
                UPDATE peering_outbound SET proposal_status = 'DECLINED', proposal_decided_at = now()
                WHERE relationship_id = :id AND proposal_id = :changeId AND proposal_status = 'PENDING'
                """).param("id", relationshipId).param(PARAM_CHANGE_ID, changeId).update();
    }

    /** A change proposed to this domain, replacing any pending before it. */
    void receiveProposal(UUID id, UUID changeId, List<Delivery.Lend> lends) {
        jdbc.sql("""
                UPDATE peering_inbound SET proposal_id = :changeId, proposed_lends = :lends::jsonb, proposal_status = 'PENDING',
                       proposed_at = now(), proposal_decided_at = NULL, proposal_decided_by = NULL
                WHERE id = :id
                """).param("id", id).param(PARAM_CHANGE_ID, changeId).param(PARAM_LENDS, lendsJson(lends)).update();
    }

    /** Decides the pending change; accepted, its grants become the relationship's. False if none was pending. */
    boolean decideProposal(UUID id, boolean accept, UUID by) {
        return jdbc.sql("""
                UPDATE peering_inbound SET proposal_status = :status, proposal_decided_at = now(), proposal_decided_by = :by,
                       lends = CASE WHEN :accept THEN proposed_lends ELSE lends END
                WHERE id = :id AND proposal_status = 'PENDING'
                """).param("id", id).param(PARAM_STATUS, accept ? "ACCEPTED" : "DECLINED").param("accept", accept).param("by", by).update() > 0;
    }

    // ---- inbound

    /**
     * A relationship asked of this domain: the requester's key, and the target key pair this domain signs with over it.
     * sourceUrl: where lookups are answered, if offered.
     */
    record NewInbound(String requesterName, String publicKey, String fingerprint, @Nullable String sourceUrl, boolean lookupsOffered,
                      String targetPrivateKey, String targetPublicKey, String targetFingerprint, @Nullable List<Delivery.Lend> lends) {
    }

    /** Records it, keeping the target private key as a secret. Needs the caller's transaction. */
    UUID insertInbound(NewInbound i) {
        UUID targetPrivateKey = secrets.keep(i.targetPrivateKey());
        return jdbc.sql("""
                INSERT INTO peering_inbound (requester_name, public_key, fingerprint, status, source_url, lookups_offered,
                                             target_private_key_secret_id, target_public_key, target_fingerprint, lends)
                VALUES (:name, :key, :fingerprint, 'PENDING', :url, :lookups, :targetPrivate, :targetPublic, :targetFingerprint, :lends::jsonb)
                RETURNING id
                """).param(PARAM_LENDS, lendsJson(i.lends())).param("name", i.requesterName()).param("key", i.publicKey())
                .param(PARAM_FINGERPRINT, i.fingerprint()).param("url", i.sourceUrl()).param("lookups", i.lookupsOffered())
                .param("targetPrivate", targetPrivateKey).param("targetPublic", i.targetPublicKey())
                .param("targetFingerprint", i.targetFingerprint()).query(UUID.class).single();
    }


    private static final String INBOUND_SELECT = """
            SELECT i.*, u.display_name AS decided_by_name, p.display_name AS proposal_by_name FROM peering_inbound i
            LEFT JOIN security_user u ON u.id = i.decided_by LEFT JOIN security_user p ON p.id = i.proposal_decided_by
            """;

    List<Inbound> inbound() {
        return jdbc.sql(INBOUND_SELECT + " ORDER BY i.requested_at").query(PeeringRelationshipStore::mapInbound).list();
    }

    Optional<Inbound> inbound(UUID id) {
        return jdbc.sql(INBOUND_SELECT + " WHERE i.id = :id").param("id", id).query(PeeringRelationshipStore::mapInbound).optional();
    }

    /** Moves a relationship from one status to another; false if it wasn't in the expected one. */
    boolean decide(UUID id, InboundStatus from, InboundStatus to, UUID by) {
        return jdbc.sql("""
                UPDATE peering_inbound SET status = :to, decided_at = now(), decided_by = :by WHERE id = :id AND status = :from
                """).param("id", id).param("from", from.name()).param("to", to.name()).param("by", by).update() > 0;
    }

    /**
     * Which of these messages have been applied over a relationship (docs/ntrloc-operational-problems-design.md §3.6):
     * everything at or below the mark, and those recorded above it. Messages arrive out of sequence (those held at the
     * source come later), so a mark alone can't say.
     */
    java.util.Set<Long> appliedAmong(UUID id, java.util.Collection<Long> sequences) {
        if (sequences.isEmpty()) return java.util.Set.of();
        long mark = jdbc.sql("SELECT last_applied_sequence FROM peering_inbound WHERE id = :id").param("id", id).query(Long.class).single();
        var applied = new java.util.HashSet<Long>();
        sequences.stream().filter(s -> s <= mark).forEach(applied::add);
        applied.addAll(jdbc.sql("SELECT sequence FROM peering_inbound_applied WHERE inbound_id = :id AND sequence IN (:sequences)")
                .param("id", id).param("sequences", java.util.List.copyOf(sequences)).query(Long.class).list());
        return applied;
    }

    /**
     * Records a message as applied, in the transaction that applied it, so a message is never applied twice. The mark
     * moves up over whatever is now applied without a gap, and what it passes is forgotten; above a gap (a message still
     * held at the source), what's applied is kept until the gap fills.
     */
    void recordApplied(UUID id, long sequence) {
        long mark = jdbc.sql("SELECT last_applied_sequence FROM peering_inbound WHERE id = :id FOR UPDATE").param("id", id).query(Long.class).single();
        if (sequence <= mark) return;
        if (sequence > mark + 1) {
            jdbc.sql("INSERT INTO peering_inbound_applied (inbound_id, sequence) VALUES (:id, :sequence) ON CONFLICT DO NOTHING")
                    .param("id", id).param("sequence", sequence).update();
            jdbc.sql("UPDATE peering_inbound SET last_received_at = now() WHERE id = :id").param("id", id).update();
            return;
        }
        long moved = sequence;
        while (true) { // over what's recorded just above, a page at a time
            var next = jdbc.sql("SELECT sequence FROM peering_inbound_applied WHERE inbound_id = :id AND sequence > :from ORDER BY sequence LIMIT 500")
                    .param("id", id).param("from", moved).query(Long.class).list();
            int i = 0;
            while (i < next.size() && next.get(i) == moved + 1) moved = next.get(i++);
            if (i < next.size() || next.size() < 500) break;
        }
        jdbc.sql("UPDATE peering_inbound SET last_applied_sequence = :mark, last_received_at = now() WHERE id = :id")
                .param("id", id).param("mark", moved).update();
        jdbc.sql("DELETE FROM peering_inbound_applied WHERE inbound_id = :id AND sequence <= :mark").param("id", id).param("mark", moved).update();
    }

    void recordReceived(UUID id) {
        jdbc.sql("UPDATE peering_inbound SET last_received_at = now() WHERE id = :id").param("id", id).update();
    }

    private static Inbound mapInbound(ResultSet rs, int row) throws SQLException {
        return new Inbound(rs.getObject("id", UUID.class), rs.getString("requester_name"), rs.getString("public_key"),
                rs.getString(PARAM_FINGERPRINT), InboundStatus.valueOf(rs.getString(PARAM_STATUS)), instant(rs, "requested_at"),
                instant(rs, "decided_at"), rs.getObject("decided_by", UUID.class), rs.getString("decided_by_name"),
                rs.getLong("last_applied_sequence"), instant(rs, "last_received_at"), rs.getString("source_url"), rs.getBoolean("lookups_offered"),
                rs.getObject("target_private_key_secret_id", UUID.class), rs.getString("target_fingerprint"), lends(rs.getString(PARAM_LENDS)), proposal(rs));
    }

    private static @Nullable Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }
}
