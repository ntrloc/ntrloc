/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.peering;

import org.ntrloc.graph.peering.exchange.Delivery;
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

/** peering_outbound and peering_inbound (V1_0_0_1__baseline.sql). */
public class PeeringRelationshipStore {

    private static final String PARAM_LENDS = "lends";
    private static final String PARAM_FINGERPRINT = "fingerprint";
    private static final String PARAM_STATUS = "status";
    private static final String PARAM_CHANGE_ID = "changeId";

    /** How a relationship stands, as its source. */
    public enum OutboundStatus {
        /** Asked for, waiting for the target's admin. */
        REQUESTED,

        /** Accepted: lending goes on. */
        ACCEPTED,

        /** Turned down by the target. */
        REJECTED,

        /** Ended. */
        REVOKED;

        /**
         * Rejected and revoked are final: a relationship never comes back from them (asking again makes a new one).
         *
         * @return whether it is final
         */
        public boolean finished() {
            return this == REJECTED || this == REVOKED;
        }
    }

    /** How a relationship stands, as its target. */
    public enum InboundStatus {
        /** Asked for, waiting for an admin here. */
        PENDING,

        /** Accepted: lending goes on. */
        ACCEPTED,

        /** Turned down. */
        REJECTED,

        /** Ended. */
        REVOKED;

        /**
         * Whether it is final: rejected and revoked relationships never come back.
         *
         * @return whether it is
         */
        public boolean finished() {
            return this == REJECTED || this == REVOKED;
        }
    }

    /** How a proposed change to what a relationship lends stands. */
    public enum ProposalStatus {
        /** Waiting for a decision. */
        PENDING,

        /** Accepted. */
        ACCEPTED,

        /** Declined. */
        DECLINED
    }

    /**
     * A change to what a relationship lends: the grants proposed, whole, and how the proposal stands. by: who proposed
     * it (outbound) or decided it (inbound), by name. decidedAt: when it was accepted or declined, if it was (outbound:
     * when this domain learned so).
     *
     * @param id the change
     * @param lends the grants proposed, whole
     * @param status how it stands
     * @param proposedAt when it was proposed
     * @param by who proposed it (outbound) or decided it (inbound), by name
     * @param decidedAt when it was accepted or declined, if it was
     */
    public record Proposal(UUID id, List<Delivery.Lend> lends, ProposalStatus status, Instant proposedAt, @Nullable String by,
                    @Nullable Instant decidedAt) {
    }



    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcClient jdbc;
    private final SecretStore secrets;

    /**
     * Creates the store.
     *
     * @param jdbc runs the SQL
     * @param secrets keeps the private keys
     */
    public PeeringRelationshipStore(JdbcClient jdbc, SecretStore secrets) {
        this.jdbc = jdbc;
        this.secrets = secrets;
    }

    /**
     * Whether relationships' private keys can be kept: not without graph.security.secret.key.
     *
     * @return whether they can
     */
    public boolean canKeepKeys() {
        return secrets.canKeep();
    }

    /**
     * This domain's private key for a relationship it sends over; null once finished.
     *
     * @param relationship the relationship
     * @return the key, or null
     */
    public @Nullable String privateKey(OutboundRelationshipRecord relationship) {
        return relationship.privateKeySecretId() == null ? null : secrets.read(relationship.privateKeySecretId());
    }

    /**
     * The key this domain signs with as target of a relationship it receives over.
     *
     * @param relationship the relationship
     * @return the key, or null
     */
    public @Nullable String targetPrivateKey(InboundRelationshipRecord relationship) {
        return relationship.targetPrivateKeySecretId() == null ? null : secrets.read(relationship.targetPrivateKeySecretId());
    }

    private static @Nullable String lendsJson(@Nullable List<Delivery.Lend> lends) {
        return lends == null ? null : JSON.writeValueAsString(lends);
    }

    private static @Nullable List<Delivery.Lend> lends(@Nullable String json) {
        return json == null ? null : List.of(JSON.readValue(json, Delivery.Lend[].class));
    }

    // ---- outbound

    /**
     * A relationship this domain asked for, as the target answered: this domain's keys for it, and the target's.
     *
     * @param relationshipId the relationship
     * @param targetUrl where the target is reached
     * @param targetName what it calls itself
     * @param privateKey this domain's private key
     * @param publicKey this domain's public key
     * @param fingerprint its fingerprint
     * @param status the status the target answered
     * @param requestedBy who asked
     * @param lookupsOffered whether lookups are offered
     * @param targetPublicKey the target's public key
     * @param targetFingerprint its fingerprint
     * @param lends what it lends
     */
    public record NewOutbound(UUID relationshipId, String targetUrl, String targetName, String privateKey, String publicKey, String fingerprint,
                       OutboundStatus status, UUID requestedBy, boolean lookupsOffered, @Nullable String targetPublicKey,
                       @Nullable String targetFingerprint, List<Delivery.Lend> lends) {
    }

    /**
     * Records it, keeping its private key as a secret. Needs the caller's transaction.
     *
     * @param o the relationship
     */
    public void insertOutbound(NewOutbound o) {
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

    /**
     * Every relationship this domain sends over.
     *
     * @return the relationships
     */
    public List<OutboundRelationshipRecord> outbound() {
        return jdbc.sql(OUTBOUND_SELECT + " ORDER BY o.requested_at").query(PeeringRelationshipStore::mapOutbound).list();
    }

    /**
     * The relationships this domain sends over in one status.
     *
     * @param status its status
     * @return the relationships
     */
    public List<OutboundRelationshipRecord> outbound(OutboundStatus status) {
        return jdbc.sql(OUTBOUND_SELECT + " WHERE o.status = :status ORDER BY o.requested_at")
                .param(PARAM_STATUS, status.name()).query(PeeringRelationshipStore::mapOutbound).list();
    }

    /**
     * A relationship this domain sends over.
     *
     * @param relationshipId the relationship
     * @return the relationship, or empty
     */
    public Optional<OutboundRelationshipRecord> outbound(UUID relationshipId) {
        return jdbc.sql(OUTBOUND_SELECT + " WHERE o.relationship_id = :id")
                .param("id", relationshipId).query(PeeringRelationshipStore::mapOutbound).optional();
    }

    /**
     * Records the status the target says the relationship has; true if it changed. Null (it didn't say) changes nothing.
     *
     * @param relationshipId the relationship
     * @param status its status
     * @return whether it changed
     */
    public boolean recordStatus(UUID relationshipId, @Nullable OutboundStatus status) {
        return status != null && jdbc.sql("""
                UPDATE peering_outbound SET status = :status, status_changed_at = now()
                WHERE relationship_id = :id AND status <> :status
                """).param("id", relationshipId).param(PARAM_STATUS, status.name()).update() > 0;
    }

    /**
     * What the target said, in a signed answer, of whether it can hold copies; null (it didn't say) changes nothing.
     *
     * @param relationshipId the relationship
     * @param holdsCopies whether the target can hold copies; null if it did not say
     */
    public void recordHoldsCopies(UUID relationshipId, @Nullable Boolean holdsCopies) {
        if (holdsCopies == null) return;
        jdbc.sql("UPDATE peering_outbound SET target_holds_copies = :holds WHERE relationship_id = :id")
                .param("id", relationshipId).param("holds", holdsCopies).update();
    }

    /**
     * What the target calls itself and where it's reached, as it last said; true if either changed.
     *
     * @param relationshipId the relationship
     * @param name its name
     * @param url where it is reached
     * @return whether either changed
     */
    public boolean recordTarget(UUID relationshipId, String name, String url) {
        return jdbc.sql("""
                UPDATE peering_outbound SET target_name = :name, target_url = :url
                WHERE relationship_id = :id AND (target_name <> :name OR target_url <> :url)
                """).param("id", relationshipId).param("name", name).param("url", url).update() > 0;
    }

    /**
     * This domain as the target last heard it.
     *
     * @param relationshipId the relationship
     * @param name its name
     * @param url where it is reached
     */
    public void recordToldTarget(UUID relationshipId, String name, @Nullable String url) {
        jdbc.sql("UPDATE peering_outbound SET told_name = :name, told_url = :url WHERE relationship_id = :id")
                .param("id", relationshipId).param("name", name).param("url", url).update();
    }

    /**
     * Ends this domain's side of a finished relationship: the private key goes (nothing can be signed with it again),
     * and with it everything queued or sent over it. Needs the caller's transaction.
     *
     * @param relationshipId the relationship
     */
    public void finishOutbound(UUID relationshipId) {
        jdbc.sql("DELETE FROM peering_outbox WHERE relationship_id = :id").param("id", relationshipId).update();
        Optional<UUID> privateKey = jdbc.sql("SELECT private_key_secret_id FROM peering_outbound WHERE relationship_id = :id FOR UPDATE")
                .param("id", relationshipId).query(UUID.class).optional();
        jdbc.sql("UPDATE peering_outbound SET private_key_secret_id = NULL WHERE relationship_id = :id").param("id", relationshipId).update();
        privateKey.ifPresent(secrets::remove);
    }

    /**
     * Finished relationships this domain still holds a key or queue for: cleanup that didn't complete.
     *
     * @return the relationships' ids
     */
    public List<UUID> unfinishedCleanups() {
        return jdbc.sql("""
                SELECT relationship_id FROM peering_outbound o WHERE status IN ('REJECTED', 'REVOKED')
                AND (private_key_secret_id IS NOT NULL OR EXISTS (SELECT 1 FROM peering_outbox b WHERE b.relationship_id = o.relationship_id))
                """).query(UUID.class).list();
    }

    /**
     * The relationships this domain receives over in one status.
     *
     * @param status its status
     * @return the relationships
     */
    public List<InboundRelationshipRecord> inbound(InboundStatus status) {
        return jdbc.sql(INBOUND_SELECT + " WHERE i.status = :status ORDER BY i.requested_at")
                .param(PARAM_STATUS, status.name()).query(PeeringRelationshipStore::mapInbound).list();
    }

    private static OutboundRelationshipRecord mapOutbound(ResultSet rs, int row) throws SQLException {
        return new OutboundRelationshipRecord(rs.getObject("relationship_id", UUID.class), rs.getString("target_url"), rs.getString("target_name"),
                rs.getObject("private_key_secret_id", UUID.class), rs.getString(PARAM_FINGERPRINT), OutboundStatus.valueOf(rs.getString(PARAM_STATUS)),
                instant(rs, "requested_at"), rs.getString("requested_by_name"), instant(rs, "status_changed_at"),
                rs.getBoolean("lookups_offered"),
                rs.getString("target_public_key"), rs.getString("target_fingerprint"), lends(rs.getString(PARAM_LENDS)), proposal(rs),
                rs.getObject("target_holds_copies", Boolean.class), rs.getString("told_name"), rs.getString("told_url"));
    }

    private static @Nullable Proposal proposal(ResultSet rs) throws SQLException {
        UUID id = rs.getObject("proposal_id", UUID.class);
        if (id == null) return null;
        return new Proposal(id, lends(rs.getString("proposed_lends")), ProposalStatus.valueOf(rs.getString("proposal_status")),
                instant(rs, "proposed_at"), rs.getString("proposal_by_name"), instant(rs, "proposal_decided_at"));
    }

    // ---- what changed here because of what arrived

    /**
     * A change made here because of what arrived over an inbound relationship, in plain words, as it was made.
     *
     * @param changedAt when
     * @param description what, in plain words
     */
    public record ChangeHere(Instant changedAt, String description) {
    }

    /**
     * Records the changes made here because of what arrived.
     *
     * @param relationshipId the relationship
     * @param descriptions the changes, in plain words
     */
    public void recordChanges(UUID relationshipId, List<String> descriptions) {
        descriptions.forEach(d -> jdbc.sql("INSERT INTO peering_inbound_change (relationship_id, description) VALUES (:id, :d)")
                .param("id", relationshipId).param("d", d).update());
    }

    /**
     * The latest changes made here because of what arrived over a relationship, newest first.
     *
     * @param relationshipId the relationship
     * @param limit at most this many
     * @return the changes
     */
    public List<ChangeHere> changesHere(UUID relationshipId, int limit) {
        return jdbc.sql("""
                SELECT changed_at, description FROM peering_inbound_change WHERE relationship_id = :id ORDER BY changed_at DESC, id DESC LIMIT :limit
                """).param("id", relationshipId).param("limit", limit)
                .query((rs, _) -> new ChangeHere(rs.getTimestamp("changed_at").toInstant(), rs.getString("description"))).list();
    }

    // ---- changes

    /**
     * Records a change this domain proposed, replacing any before it.
     *
     * @param relationshipId the relationship
     * @param changeId the change
     * @param lends the grants, whole
     * @param by who did it
     */
    public void propose(UUID relationshipId, UUID changeId, List<Delivery.Lend> lends, UUID by) {
        jdbc.sql("""
                UPDATE peering_outbound SET proposal_id = :changeId, proposed_lends = :lends::jsonb, proposal_status = 'PENDING',
                       proposed_at = now(), proposed_by = :by, proposal_decided_at = NULL
                WHERE relationship_id = :id
                """).param("id", relationshipId).param(PARAM_CHANGE_ID, changeId).param(PARAM_LENDS, lendsJson(lends)).param("by", by).update();
    }

    /**
     * The target accepted the change: its grants are the relationship's now. False if it wasn't the change pending (one
     * proposed since, or already applied). Joins the caller's transaction.
     *
     * @param relationshipId the relationship
     * @param changeId the change
     * @return whether it was the change pending
     */
    public boolean changeAccepted(UUID relationshipId, UUID changeId) {
        return jdbc.sql("""
                UPDATE peering_outbound SET lends = proposed_lends, proposal_status = 'ACCEPTED', proposal_decided_at = now()
                WHERE relationship_id = :id AND proposal_id = :changeId AND proposal_status = 'PENDING'
                """).param("id", relationshipId).param(PARAM_CHANGE_ID, changeId).update() > 0;
    }

    /**
     * The target declined the change.
     *
     * @param relationshipId the relationship
     * @param changeId the change
     */
    public void changeDeclined(UUID relationshipId, UUID changeId) {
        jdbc.sql("""
                UPDATE peering_outbound SET proposal_status = 'DECLINED', proposal_decided_at = now()
                WHERE relationship_id = :id AND proposal_id = :changeId AND proposal_status = 'PENDING'
                """).param("id", relationshipId).param(PARAM_CHANGE_ID, changeId).update();
    }

    /**
     * A change proposed to this domain, replacing any pending before it.
     *
     * @param id the relationship
     * @param changeId the change
     * @param lends the grants, whole
     */
    public void receiveProposal(UUID id, UUID changeId, List<Delivery.Lend> lends) {
        jdbc.sql("""
                UPDATE peering_inbound SET proposal_id = :changeId, proposed_lends = :lends::jsonb, proposal_status = 'PENDING',
                       proposed_at = now(), proposal_decided_at = NULL, proposal_decided_by = NULL
                WHERE id = :id
                """).param("id", id).param(PARAM_CHANGE_ID, changeId).param(PARAM_LENDS, lendsJson(lends)).update();
    }

    /**
     * Decides the pending change; accepted, its grants become the relationship's. False if none was pending.
     *
     * @param id the relationship
     * @param accept whether to accept it
     * @param by who did it
     * @return whether one was pending
     */
    public boolean decideProposal(UUID id, boolean accept, UUID by) {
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
     *
     * @param requesterName what the source calls itself
     * @param publicKey its public key
     * @param fingerprint its fingerprint
     * @param sourceUrl where it answers lookups, if offered
     * @param lookupsOffered whether it offers lookups
     * @param targetPrivateKey this domain's private key for it
     * @param targetPublicKey this domain's public key for it
     * @param targetFingerprint its fingerprint
     * @param lends what it lends
     */
    public record NewInbound(String requesterName, String publicKey, String fingerprint, @Nullable String sourceUrl, boolean lookupsOffered,
                      String targetPrivateKey, String targetPublicKey, String targetFingerprint, @Nullable List<Delivery.Lend> lends) {
    }

    /**
     * Records it, keeping the target private key as a secret. Needs the caller's transaction.
     *
     * @param i the relationship
     * @return the relationship's id
     */
    public UUID insertInbound(NewInbound i) {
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

    /**
     * Every relationship this domain receives over.
     *
     * @return the relationships
     */
    public List<InboundRelationshipRecord> inbound() {
        return jdbc.sql(INBOUND_SELECT + " ORDER BY i.requested_at").query(PeeringRelationshipStore::mapInbound).list();
    }

    /**
     * A relationship this domain receives over.
     *
     * @param id the relationship
     * @return the relationship, or empty
     */
    public Optional<InboundRelationshipRecord> inbound(UUID id) {
        return jdbc.sql(INBOUND_SELECT + " WHERE i.id = :id").param("id", id).query(PeeringRelationshipStore::mapInbound).optional();
    }

    /**
     * What the source calls itself and where it answers lookups, as it last said; true if either changed.
     *
     * @param id the relationship
     * @param name its name
     * @param url where it is reached
     * @return whether either changed
     */
    public boolean recordSource(UUID id, String name, @Nullable String url) {
        return jdbc.sql("""
                UPDATE peering_inbound SET requester_name = :name, source_url = :url
                WHERE id = :id AND (requester_name <> :name OR source_url IS DISTINCT FROM :url)
                """).param("id", id).param("name", name).param("url", url).update() > 0;
    }

    /**
     * This domain as the source last heard it.
     *
     * @param id the relationship
     * @param name its name
     * @param url where it is reached
     */
    public void recordToldSource(UUID id, String name, @Nullable String url) {
        jdbc.sql("UPDATE peering_inbound SET told_name = :name, told_url = :url WHERE id = :id")
                .param("id", id).param("name", name).param("url", url).update();
    }

    /**
     * Moves a relationship from one status to another; false if it wasn't in the expected one.
     *
     * @param id the relationship
     * @param from the status it must be in
     * @param to its new status
     * @param by who did it
     * @return whether it moved
     */
    public boolean decide(UUID id, InboundStatus from, InboundStatus to, UUID by) {
        return jdbc.sql("""
                UPDATE peering_inbound SET status = :to, decided_at = now(), decided_by = :by WHERE id = :id AND status = :from
                """).param("id", id).param("from", from.name()).param("to", to.name()).param("by", by).update() > 0;
    }

    private static InboundRelationshipRecord mapInbound(ResultSet rs, int row) throws SQLException {
        return new InboundRelationshipRecord(rs.getObject("id", UUID.class), rs.getString("requester_name"), rs.getString("public_key"),
                rs.getString(PARAM_FINGERPRINT), InboundStatus.valueOf(rs.getString(PARAM_STATUS)), instant(rs, "requested_at"),
                instant(rs, "decided_at"), rs.getObject("decided_by", UUID.class), rs.getString("decided_by_name"),
                rs.getString("source_url"), rs.getBoolean("lookups_offered"),
                rs.getObject("target_private_key_secret_id", UUID.class), rs.getString("target_fingerprint"), lends(rs.getString(PARAM_LENDS)), proposal(rs),
                rs.getString("told_name"), rs.getString("told_url"));
    }

    private static @Nullable Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }
}
