/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.ntrloc.graph.configuration.peering.InboundRelationshipRecord;
import org.ntrloc.graph.configuration.peering.PeerPrincipals;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.InboundStatus;
import org.ntrloc.graph.inventory.item.mutation.MutationValidationException;
import org.ntrloc.graph.inventory.item.mutation.lang.ValidationError;
import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.PeeringException;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What a source delivers over an accepted relationship: messages applied in order, each in its own transaction with the
 * record that it was, and answered for one by one, applied or refused with a reason. One already applied is answered as
 * applied without applying it again, so a resend or a replay changes nothing. What each message means is
 * InboundMessageApplier's.
 */
public class InboundDeliveryService {

    private static final Logger LOG = LoggerFactory.getLogger(InboundDeliveryService.class);

    private final PeeringRelationshipService relationships;
    private final PeerPrincipals peerPrincipals;
    private final TransactionTemplate transactions;
    private final InboundRefusalService refusals;
    private final InboundStateStore states;
    private final InboundMessageApplier applier;

    /**
     * Creates the service.
     *
     * @param relationships the relationships
     * @param peerPrincipals the principal each peer's changes are made as
     * @param transactions applies each message in its own transaction
     * @param refusals records what's refused
     * @param states records what's been applied
     * @param applier applies each message
     */
    public InboundDeliveryService(PeeringRelationshipService relationships, PeerPrincipals peerPrincipals, TransactionTemplate transactions,
                                  InboundRefusalService refusals, InboundStateStore states, InboundMessageApplier applier) {
        this.relationships = relationships;
        this.peerPrincipals = peerPrincipals;
        this.transactions = transactions;
        this.refusals = refusals;
        this.states = states;
        this.applier = applier;
    }

    /**
     * Applies a batch of messages, answering for each.
     *
     * @param relationship the relationship
     * @param batch the messages
     * @return the answer for each
     */
    public Delivery.Outcome receive(InboundRelationshipRecord relationship, Delivery.Batch batch) {
        if (relationship.status() != InboundStatus.ACCEPTED) {
            throw new PeeringException(403, "This relationship is " + relationship.status().name().toLowerCase());
        }
        NtrlocPrincipal peer = peerPrincipals.forRelationship(relationship);
        Set<Long> already = states.appliedAmong(relationship.id(), batch.messages().stream().map(Delivery.Message::sequence).toList());
        List<Long> applied = new ArrayList<>();
        List<Delivery.Refused> refused = new ArrayList<>();
        Set<Long> notApplied = new HashSet<>();
        for (Delivery.Message message : batch.messages()) {
            if (already.contains(message.sequence())) {
                applied.add(message.sequence());
            } else if (message.after() != null && message.after().stream().anyMatch(notApplied::contains)) {
                refused.add(new Delivery.Refused(message.sequence(), Delivery.Reason.WAITING, "Waits for an earlier change that wasn't applied"));
                notApplied.add(message.sequence());
            } else {
                Delivery.Refused refusal = applyOne(relationship, peer, message);
                if (refusal == null) {
                    applied.add(message.sequence());
                } else {
                    refused.add(refusal);
                    notApplied.add(message.sequence());
                }
            }
        }
        states.recordReceived(relationship.id());
        LOG.info("Received {} message(s) from '{}' over {}: {} applied ({} already), {} not", batch.messages().size(), relationship.requesterName(),
                relationship.id(), applied.size(), already.size(), refused.size());
        return new Delivery.Outcome(applied, refused);
    }

    // Applies one message in its own transaction: null if it was, otherwise why not.
    private @Nullable Delivery.Refused applyOne(InboundRelationshipRecord relationship, NtrlocPrincipal peer, Delivery.Message message) {
        // Revoked while this batch was being applied: stop, and give back anything applied alongside the release.
        InboundRelationshipRecord current = relationships.inbound(relationship.id()).orElseThrow();
        if (current.status() != InboundStatus.ACCEPTED) {
            relationships.release(current, peer);
            throw new PeeringException(403, "This relationship is " + current.status().name().toLowerCase());
        }
        try {
            transactions.executeWithoutResult(_ -> {
                applier.apply(relationship.id(), message, peer);
                states.recordApplied(relationship.id(), message.sequence());
            });
            refusals.applied(relationship.id(), message);
            return null;
        } catch (RuntimeException e) {
            Delivery.Refused refusal = refusal(message, e, relationship);
            refusals.refused(relationship.id(), message, refusal);
            return refusal;
        }
    }

    /**
     * Why a message wasn't applied, as a reason and in words for an admin on either side, naming the source domain, not
     * the relationship id core's own messages know it by. Anything unexpected is FAILED: logged in full, worth
     * retrying.
     */
    private Delivery.Refused refusal(Delivery.Message message, RuntimeException e, InboundRelationshipRecord relationship) {
        Delivery.Reason reason;
        String text;
        switch (e) {
            case InboundMessageApplier.Unapplicable u -> {
                reason = u.reason;
                text = u.getMessage();
            }
            case LentNameTakenException taken -> {
                reason = Delivery.Reason.NAME_TAKEN;
                text = taken.getMessage();
            }
            case PeeringException p when p.status() == 422 -> {
                reason = Delivery.Reason.CANT_HOLD_COPIES;
                text = p.getMessage();
            }
            case PeeringException p -> {
                reason = Delivery.Reason.NOT_VALID;
                text = p.getMessage();
            }
            case MutationValidationException invalid -> {
                reason = Delivery.Reason.NOT_VALID;
                text = invalid.errors().stream().map(ValidationError::message).collect(Collectors.joining("; "));
            }
            default -> {
                reason = Delivery.Reason.FAILED;
                text = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
        }
        String id = relationship.id().toString();
        String named = "'" + relationship.requesterName() + "'";
        text = text.replace("source '" + id + "'", named).replace("'" + id + "'", named).replace(id, named);
        if (reason == Delivery.Reason.FAILED) {
            LOG.error("Applying {} {} from {} failed", message.kind(), message.sequence(), named, e);
        } else {
            LOG.warn("Refused {} {} from {}: {} ({})", message.kind(), message.sequence(), named, text, reason);
        }
        return new Delivery.Refused(message.sequence(), reason, text);
    }

}
