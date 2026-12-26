/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.peering;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.PeeringException;
import org.ntrloc.graph.peering.exchange.inbound.ProxyReceiver;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.ChangeHere;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.InboundStatus;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.NewInbound;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.NewOutbound;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.OutboundStatus;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.lang.Nullable;

/**
 * Peering relationships, every read and write: the admin's decisions on a relationship asked of this domain are checked
 * here (only a pending one is accepted or rejected, only an accepted one revoked, only a pending change decided), and a
 * revoked one gives back what was received over it. The rest goes straight to the store.
 */
public class PeeringRelationshipService {

    private static final Logger LOG = LoggerFactory.getLogger(PeeringRelationshipService.class);
    private static final String NO_RELATIONSHIP = "No relationship ";

    record Revoked(InboundRelationshipRecord relationship, ProxyReceiver.Release released) {
    }

    private final PeeringRelationshipStore store;
    /** Found when first needed: the receiver reaches the write path, whose commit observer reads relationships here. */
    private final ObjectProvider<ProxyReceiver> receiver;

    /**
     * Creates the service.
     *
     * @param store the relationships' storage
     * @param receiver gives back what was received
     */
    public PeeringRelationshipService(PeeringRelationshipStore store, ObjectProvider<ProxyReceiver> receiver) {
        this.store = store;
        this.receiver = receiver;
    }

    // ---- Decisions on a relationship asked of this domain

    /**
     * Accepts a relationship asked of this domain.
     *
     * @param id the relationship
     * @param by who did it
     * @return the relationship
     */
    public InboundRelationshipRecord accept(UUID id, UUID by) {
        return decide(id, InboundStatus.PENDING, InboundStatus.ACCEPTED, by);
    }

    /**
     * Rejects a relationship asked of this domain.
     *
     * @param id the relationship
     * @param by who did it
     * @return the relationship
     */
    public InboundRelationshipRecord reject(UUID id, UUID by) {
        return decide(id, InboundStatus.PENDING, InboundStatus.REJECTED, by);
    }

    /**
     * Accepts or declines the source's pending change to what the relationship lends.
     *
     * @param id the relationship
     * @param accept whether to accept it
     * @param by who did it
     * @return the relationship
     */
    public InboundRelationshipRecord decideChange(UUID id, boolean accept, UUID by) {
        InboundRelationshipRecord current = requireInbound(id);
        if (current.status() != InboundStatus.ACCEPTED || !store.decideProposal(id, accept, by)) {
            throw new PeeringException(409, "There's no change pending for the relationship with " + current.requesterName());
        }
        LOG.info("Change to relationship {} with '{}' {}", id, current.requesterName(), accept ? "accepted" : "declined");
        return store.inbound(id).orElseThrow();
    }

    /**
     * What revoking would remove: everything received over the relationship.
     *
     * @param id the relationship
     * @return what it would remove
     */
    public ProxyReceiver.Release revocationPreview(UUID id) {
        requireInbound(id);
        return receiver.getObject().preview(id.toString());
    }

    /**
     * Ends the relationship, and gives back everything received over it: revoking is final, so nothing received over it
     * can ever be used again. It's marked revoked first, so deliveries are refused from that moment; then proxies, the
     * links to them and the lent types go, as by.
     *
     * @param id the relationship
     * @param by who did it
     * @return the relationship, and what went
     */
    public Revoked revoke(UUID id, NtrlocPrincipal by) {
        InboundRelationshipRecord revoked = decide(id, InboundStatus.ACCEPTED, InboundStatus.REVOKED, by.id());
        ProxyReceiver.Release released = release(revoked, by);
        return new Revoked(store.inbound(id).orElseThrow(), released);
    }

    /**
     * Gives back what was received over a revoked relationship; safe to repeat, so it also finishes an interrupted one.
     *
     * @param relationship the relationship
     * @param by who did it
     * @return what was given back
     */
    public ProxyReceiver.Release release(InboundRelationshipRecord relationship, NtrlocPrincipal by) {
        ProxyReceiver.Release released = receiver.getObject().release(relationship.id().toString(), by);
        if (!released.isEmpty()) {
            LOG.info("Released what was received over {} from '{}': {} proxies, {} links, types {}", relationship.id(),
                    relationship.requesterName(), released.proxies(), released.links(), released.types());
        }
        return released;
    }

    private InboundRelationshipRecord decide(UUID id, InboundStatus from, InboundStatus to, UUID by) {
        InboundRelationshipRecord current = requireInbound(id);
        if (!store.decide(id, from, to, by)) {
            throw new PeeringException(409, "The relationship with " + current.requesterName() + " is " + current.status().name().toLowerCase()
                    + ", so it can't be made " + to.name().toLowerCase());
        }
        LOG.info("Relationship {} with '{}' is now {}", id, current.requesterName(), to);
        return store.inbound(id).orElseThrow();
    }

    private InboundRelationshipRecord requireInbound(UUID id) {
        return store.inbound(id).orElseThrow(() -> new PeeringException(404, NO_RELATIONSHIP + id));
    }

    // ---- Everything else, as the store has it

    /**
     * Whether relationships' private keys can be kept: not without graph.security.secret.key.
     *
     * @return whether they can
     */
    public boolean canKeepKeys() {
        return store.canKeepKeys();
    }

    /**
     * This domain's private key for a relationship it sends over.
     *
     * @param relationship the relationship
     * @return the key, or null once finished
     */
    public @Nullable String privateKey(OutboundRelationshipRecord relationship) {
        return store.privateKey(relationship);
    }

    /**
     * The key this domain signs with as target of a relationship it receives over.
     *
     * @param relationship the relationship
     * @return the key, or null
     */
    public @Nullable String targetPrivateKey(InboundRelationshipRecord relationship) {
        return store.targetPrivateKey(relationship);
    }

    /**
     * Records a relationship this domain asked for, keeping its private key as a secret.
     *
     * @param o the relationship
     */
    public void insertOutbound(NewOutbound o) {
        store.insertOutbound(o);
    }

    /**
     * Every relationship this domain sends over.
     *
     * @return the relationships
     */
    public List<OutboundRelationshipRecord> outbound() {
        return store.outbound();
    }

    /**
     * The relationships this domain sends over in one status.
     *
     * @param status its status
     * @return the relationships
     */
    public List<OutboundRelationshipRecord> outbound(OutboundStatus status) {
        return store.outbound(status);
    }

    /**
     * A relationship this domain sends over.
     *
     * @param relationshipId the relationship
     * @return the relationship, or empty
     */
    public Optional<OutboundRelationshipRecord> outbound(UUID relationshipId) {
        return store.outbound(relationshipId);
    }

    /**
     * Records the status the target says the relationship has; null changes nothing.
     *
     * @param relationshipId the relationship
     * @param status its status
     * @return whether it changed
     */
    public boolean recordStatus(UUID relationshipId, @Nullable OutboundStatus status) {
        return store.recordStatus(relationshipId, status);
    }

    /**
     * Records whether the target can hold copies; null changes nothing.
     *
     * @param relationshipId the relationship
     * @param holdsCopies whether the target can hold copies; null if it did not say
     */
    public void recordHoldsCopies(UUID relationshipId, @Nullable Boolean holdsCopies) {
        store.recordHoldsCopies(relationshipId, holdsCopies);
    }

    /**
     * Records what the target calls itself and where it is reached.
     *
     * @param relationshipId the relationship
     * @param name its name
     * @param url where it is reached
     * @return whether either changed
     */
    public boolean recordTarget(UUID relationshipId, String name, String url) {
        return store.recordTarget(relationshipId, name, url);
    }

    /**
     * Records this domain as the target last heard it.
     *
     * @param relationshipId the relationship
     * @param name its name
     * @param url where it is reached
     */
    public void recordToldTarget(UUID relationshipId, String name, @Nullable String url) {
        store.recordToldTarget(relationshipId, name, url);
    }

    /**
     * Records what the source calls itself and where it answers lookups.
     *
     * @param id the relationship
     * @param name its name
     * @param url where it is reached
     * @return whether either changed
     */
    public boolean recordSource(UUID id, String name, @Nullable String url) {
        return store.recordSource(id, name, url);
    }

    /**
     * Records this domain as the source last heard it.
     *
     * @param id the relationship
     * @param name its name
     * @param url where it is reached
     */
    public void recordToldSource(UUID id, String name, @Nullable String url) {
        store.recordToldSource(id, name, url);
    }

    /**
     * Where the target is reached, set by an admin here: for a target that moved before this domain heard it say so.
     * Only while the relationship is open; it says its own URL again in its next answer.
     *
     * @param relationshipId the relationship
     * @param url where it is reached
     * @return the relationship
     */
    public OutboundRelationshipRecord moveTarget(UUID relationshipId, String url) {
        OutboundRelationshipRecord relationship = store.outbound(relationshipId)
                .orElseThrow(() -> new PeeringException(404, NO_RELATIONSHIP + relationshipId));
        if (relationship.status().finished()) {
            throw new PeeringException(409, "The relationship with " + relationship.targetName() + " is over");
        }
        if (store.recordTarget(relationshipId, relationship.targetName(), url)) {
            LOG.info("Relationship {} with {}: now reached at {}", relationshipId, relationship.targetName(), url);
        }
        return store.outbound(relationshipId).orElseThrow();
    }

    /**
     * Ends this domain's side of a finished relationship: its private key goes, with what was queued or sent.
     *
     * @param relationshipId the relationship
     */
    public void finishOutbound(UUID relationshipId) {
        store.finishOutbound(relationshipId);
    }

    /**
     * Finished relationships this domain still holds a key or queue for.
     *
     * @return the relationships' ids
     */
    public List<UUID> unfinishedCleanups() {
        return store.unfinishedCleanups();
    }

    /**
     * Records a change this domain proposed, replacing any before it.
     *
     * @param relationshipId the relationship
     * @param changeId the change
     * @param lends the grants, whole
     * @param by who did it
     */
    public void propose(UUID relationshipId, UUID changeId, List<Delivery.Lend> lends, UUID by) {
        store.propose(relationshipId, changeId, lends, by);
    }

    /**
     * The target accepted the change.
     *
     * @param relationshipId the relationship
     * @param changeId the change
     * @return whether it was the change pending
     */
    public boolean changeAccepted(UUID relationshipId, UUID changeId) {
        return store.changeAccepted(relationshipId, changeId);
    }

    /**
     * The target declined the change.
     *
     * @param relationshipId the relationship
     * @param changeId the change
     */
    public void changeDeclined(UUID relationshipId, UUID changeId) {
        store.changeDeclined(relationshipId, changeId);
    }

    /**
     * Records a relationship asked of this domain, keeping its private key as a secret.
     *
     * @param i the relationship
     * @return the relationship's id
     */
    public UUID insertInbound(NewInbound i) {
        return store.insertInbound(i);
    }

    /**
     * Every relationship this domain receives over.
     *
     * @return the relationships
     */
    public List<InboundRelationshipRecord> inbound() {
        return store.inbound();
    }

    /**
     * The relationships this domain receives over in one status.
     *
     * @param status its status
     * @return the relationships
     */
    public List<InboundRelationshipRecord> inbound(InboundStatus status) {
        return store.inbound(status);
    }

    /**
     * A relationship this domain receives over.
     *
     * @param id the relationship
     * @return the relationship, or empty
     */
    public Optional<InboundRelationshipRecord> inbound(UUID id) {
        return store.inbound(id);
    }

    /**
     * Records a change proposed to this domain, replacing any pending before it.
     *
     * @param id the relationship
     * @param changeId the change
     * @param lends the grants, whole
     */
    public void receiveProposal(UUID id, UUID changeId, List<Delivery.Lend> lends) {
        store.receiveProposal(id, changeId, lends);
    }

    /**
     * Records the changes made here because of what arrived.
     *
     * @param relationshipId the relationship
     * @param descriptions the changes, in plain words
     */
    public void recordChanges(UUID relationshipId, List<String> descriptions) {
        store.recordChanges(relationshipId, descriptions);
    }

    /**
     * The latest changes made here because of what arrived, newest first.
     *
     * @param relationshipId the relationship
     * @param limit at most this many
     * @return the changes
     */
    public List<ChangeHere> changesHere(UUID relationshipId, int limit) {
        return store.changesHere(relationshipId, limit);
    }
}
