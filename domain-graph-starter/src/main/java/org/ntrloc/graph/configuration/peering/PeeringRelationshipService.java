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
    // Found when first needed: the receiver reaches the write path, whose commit observer reads relationships here.
    private final ObjectProvider<ProxyReceiver> receiver;

    public PeeringRelationshipService(PeeringRelationshipStore store, ObjectProvider<ProxyReceiver> receiver) {
        this.store = store;
        this.receiver = receiver;
    }

    // ---- Decisions on a relationship asked of this domain

    public InboundRelationshipRecord accept(UUID id, UUID by) {
        return decide(id, InboundStatus.PENDING, InboundStatus.ACCEPTED, by);
    }

    public InboundRelationshipRecord reject(UUID id, UUID by) {
        return decide(id, InboundStatus.PENDING, InboundStatus.REJECTED, by);
    }

    /** Accepts or declines the source's pending change to what the relationship lends (§11.13). */
    public InboundRelationshipRecord decideChange(UUID id, boolean accept, UUID by) {
        InboundRelationshipRecord current = requireInbound(id);
        if (current.status() != InboundStatus.ACCEPTED || !store.decideProposal(id, accept, by)) {
            throw new PeeringException(409, "There's no change pending for the relationship with " + current.requesterName());
        }
        LOG.info("Change to relationship {} with '{}' {}", id, current.requesterName(), accept ? "accepted" : "declined");
        return store.inbound(id).orElseThrow();
    }

    /** What revoking would remove: everything received over the relationship (§11.8). */
    public ProxyReceiver.Release revocationPreview(UUID id) {
        requireInbound(id);
        return receiver.getObject().preview(id.toString());
    }

    /**
     * Ends the relationship, and gives back everything received over it (§11.8): revoking is final, so nothing received
     * over it can ever be used again. It's marked revoked first, so deliveries are refused from that moment; then
     * proxies, the links to them and the lent types go, as by.
     */
    public Revoked revoke(UUID id, NtrlocPrincipal by) {
        InboundRelationshipRecord revoked = decide(id, InboundStatus.ACCEPTED, InboundStatus.REVOKED, by.id());
        ProxyReceiver.Release released = release(revoked, by);
        return new Revoked(store.inbound(id).orElseThrow(), released);
    }

    /** Gives back what was received over a revoked relationship; safe to repeat, so it also finishes an interrupted one. */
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

    public boolean canKeepKeys() {
        return store.canKeepKeys();
    }

    public @Nullable String privateKey(OutboundRelationshipRecord relationship) {
        return store.privateKey(relationship);
    }

    public @Nullable String targetPrivateKey(InboundRelationshipRecord relationship) {
        return store.targetPrivateKey(relationship);
    }

    public void insertOutbound(NewOutbound o) {
        store.insertOutbound(o);
    }

    public List<OutboundRelationshipRecord> outbound() {
        return store.outbound();
    }

    public List<OutboundRelationshipRecord> outbound(OutboundStatus status) {
        return store.outbound(status);
    }

    public Optional<OutboundRelationshipRecord> outbound(UUID relationshipId) {
        return store.outbound(relationshipId);
    }

    public boolean recordStatus(UUID relationshipId, @Nullable OutboundStatus status) {
        return store.recordStatus(relationshipId, status);
    }

    public void recordHoldsCopies(UUID relationshipId, @Nullable Boolean holdsCopies) {
        store.recordHoldsCopies(relationshipId, holdsCopies);
    }

    public boolean recordTarget(UUID relationshipId, String name, String url) {
        return store.recordTarget(relationshipId, name, url);
    }

    public void recordToldTarget(UUID relationshipId, String name, @Nullable String url) {
        store.recordToldTarget(relationshipId, name, url);
    }

    public boolean recordSource(UUID id, String name, @Nullable String url) {
        return store.recordSource(id, name, url);
    }

    public void recordToldSource(UUID id, String name, @Nullable String url) {
        store.recordToldSource(id, name, url);
    }

    /**
     * Where the target is reached, set by an admin here: for a target that moved before this domain heard it say so.
     * Only while the relationship is open; it says its own URL again in its next answer.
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

    public void finishOutbound(UUID relationshipId) {
        store.finishOutbound(relationshipId);
    }

    public List<UUID> unfinishedCleanups() {
        return store.unfinishedCleanups();
    }

    public void propose(UUID relationshipId, UUID changeId, List<Delivery.Lend> lends, UUID by) {
        store.propose(relationshipId, changeId, lends, by);
    }

    public boolean changeAccepted(UUID relationshipId, UUID changeId) {
        return store.changeAccepted(relationshipId, changeId);
    }

    public void changeDeclined(UUID relationshipId, UUID changeId) {
        store.changeDeclined(relationshipId, changeId);
    }

    public UUID insertInbound(NewInbound i) {
        return store.insertInbound(i);
    }

    public List<InboundRelationshipRecord> inbound() {
        return store.inbound();
    }

    public List<InboundRelationshipRecord> inbound(InboundStatus status) {
        return store.inbound(status);
    }

    public Optional<InboundRelationshipRecord> inbound(UUID id) {
        return store.inbound(id);
    }

    public void receiveProposal(UUID id, UUID changeId, List<Delivery.Lend> lends) {
        store.receiveProposal(id, changeId, lends);
    }

    public void recordChanges(UUID relationshipId, List<String> descriptions) {
        store.recordChanges(relationshipId, descriptions);
    }

    public List<ChangeHere> changesHere(UUID relationshipId, int limit) {
        return store.changesHere(relationshipId, limit);
    }
}
