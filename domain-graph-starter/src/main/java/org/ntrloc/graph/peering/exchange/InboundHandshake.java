/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import org.ntrloc.graph.configuration.peering.InboundRelationshipRecord;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore;
import org.ntrloc.graph.configuration.peering.PeeringSelfRecord;
import org.ntrloc.graph.configuration.peering.PeeringSelfService;
import java.net.URI;
import java.security.KeyPair;
import java.security.PublicKey;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.transaction.support.TransactionTemplate;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.InboundStatus;
import org.springframework.lang.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.ObjectMapper;

/**
 * The receiving side of a relationship: holds a request as pending until an admin here accepts it, answers its source's
 * status checks, and takes proposed changes. A request proves only that its sender holds the key it sent; who that is,
 * the admins settle by comparing fingerprints.
 */
public class InboundHandshake {

    private static final Logger LOG = LoggerFactory.getLogger(InboundHandshake.class);
    private static final int MAX_NAME_LENGTH = PeeringSelfService.MAX_NAME_LENGTH;

    private final PeeringSelfService self;
    private final PeeringRelationshipService store;
    private final ObjectMapper objectMapper;
    private final boolean holdsCopies;
    private final TransactionTemplate transactions;

    /**
     * Whether this domain can hold copies of what's lent to it: said in its answers, so a source offers only what it can take.
     *
     * @return whether it can
     */
    public boolean holdsCopies() {
        return holdsCopies;
    }

    InboundHandshake(PeeringSelfService self, PeeringRelationshipService store, ObjectMapper objectMapper, boolean holdsCopies, TransactionTemplate transactions) {
        this.holdsCopies = holdsCopies;
        this.transactions = transactions;
        this.self = self;
        this.store = store;
        this.objectMapper = objectMapper;
    }

    /**
     * A relationship request from a source: checked, held as pending for an admin here, and answered.
     *
     * @param body the request
     * @param timestamp when it was signed
     * @param signature its signature
     * @return the answer
     */
    public Delivery.RelationshipResponse receiveRequest(String body, long timestamp, String signature) {
        PeeringSelfRecord us = self.current().orElseThrow(() -> new PeeringException(409, "This domain isn't set up for peering yet"));
        Delivery.RelationshipRequest request;
        try {
            request = objectMapper.readValue(body, Delivery.RelationshipRequest.class);
        } catch (RuntimeException e) {
            throw new PeeringException(400, "Not a relationship request");
        }
        String name = request.name() == null ? "" : request.name().strip();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw new PeeringException(400, "A request needs a name of 1 to " + MAX_NAME_LENGTH + " characters");
        }
        PublicKey key;
        try {
            key = RequestSigning.decodePublicKey(request.publicKey());
        } catch (IllegalArgumentException e) {
            throw new PeeringException(400, e.getMessage());
        }
        if (!RequestSigning.verify(key, RequestSigning.REQUEST_SUBJECT, Instant.ofEpochMilli(timestamp), body, signature, Instant.now())) {
            throw new PeeringException(401, "The request isn't signed with the key it carries");
        }
        refuseCopiesUnlessHeld(us.name(), request.lends());
        if (!store.canKeepKeys()) {
            throw new PeeringException(503, "This domain can't take relationships until it's set up to keep their keys");
        }
        String fingerprint = RequestSigning.fingerprint(key);
        String sourceUrl = request.offersLookups() ? httpUrl(request.url()) : null;
        KeyPair targetKeys = RequestSigning.generateKeyPair();
        String targetPublic = RequestSigning.encode(targetKeys.getPublic());
        String targetFingerprint = RequestSigning.fingerprint(targetKeys.getPublic());
        PeeringRelationshipStore.NewInbound inbound = new PeeringRelationshipStore.NewInbound(name, RequestSigning.encode(key), fingerprint,
                sourceUrl, request.offersLookups(), RequestSigning.encode(targetKeys.getPrivate()), targetPublic, targetFingerprint, request.lends());
        // The answer tells the source this domain's name; its URL, the source's next status check.
        UUID id = transactions.execute(_ -> {
            UUID inserted = store.insertInbound(inbound);
            store.recordToldSource(inserted, us.name(), null);
            return inserted;
        });
        LOG.info("Relationship requested by '{}': {}, fingerprint {} (ours {}){}; pending an admin's decision", name, id, fingerprint,
                targetFingerprint, sourceUrl == null ? "" : ", offering lookups at " + sourceUrl);
        return new Delivery.RelationshipResponse(id, us.name(), InboundStatus.PENDING.name(), targetPublic, holdsCopies);
    }

    /**
     * As receiveRequest, telling PeeringResponseSigning which relationship's key to sign the answer with.
     *
     * @param body the request
     * @param timestamp when it was signed
     * @param signature its signature
     * @param http the HTTP request, which carries the relationship to sign with
     * @return the answer
     */
    public Delivery.RelationshipResponse receiveRequest(String body, long timestamp, String signature, jakarta.servlet.http.HttpServletRequest http) {
        Delivery.RelationshipResponse answer = receiveRequest(body, timestamp, signature);
        http.setAttribute(PeeringResponseSigning.RESPONDING_FOR, answer.relationshipId());
        return answer;
    }

    private static String httpUrl(@Nullable String url) {
        String trimmed = url == null ? "" : OutboundHandshake.withoutTrailingSlashes(url.strip());
        try {
            URI uri = URI.create(trimmed);
            if (("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && uri.getHost() != null) return trimmed;
        } catch (IllegalArgumentException e) {
            // falls through
        }
        throw new PeeringException(400, "A request offering lookups needs the http(s) URL they're answered at");
    }

    /**
     * The relationship a request is signed for, if it is: whatever its status (a pending one may ask how it stands).
     *
     * @param relationshipId the relationship's id, as sent
     * @param timestamp when the request was signed
     * @param body the request's body
     * @param signature its signature
     * @return the relationship, or empty if the signature doesn't check out
     */
    public Optional<InboundRelationshipRecord> authenticate(String relationshipId, long timestamp, String body, String signature) {
        UUID id;
        try {
            id = UUID.fromString(relationshipId);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        return store.inbound(id).filter(r -> RequestSigning.verify(RequestSigning.decodePublicKey(r.publicKey()), relationshipId,
                Instant.ofEpochMilli(timestamp), body, signature, Instant.now()));
    }

    /**
     * How the relationship stands, for its source's status check, with a change pending decided or not, and this domain
     * as it is now. What the check says of the source (Delivery.Identity, signed with its key) is taken first, if the
     * relationship is open; told: this domain as the source has now heard it.
     *
     * @param relationship the relationship
     * @param body the status check's body
     * @return the answer
     */
    public Map<String, String> answerStatus(InboundRelationshipRecord relationship, String body) {
        if (!relationship.status().finished() && !body.isBlank()) recordSource(relationship, body);
        Map<String, String> answer = new LinkedHashMap<>();
        answer.put("status", relationship.status().name());
        answer.put("holdsCopies", Boolean.toString(holdsCopies));
        if (relationship.proposal() != null) {
            answer.put("changeId", relationship.proposal().id().toString());
            answer.put("change", relationship.proposal().status().name());
        }
        self.current().ifPresent(us -> {
            answer.put("name", us.name());
            answer.put("url", us.url());
            if (!relationship.status().finished()) store.recordToldSource(relationship.id(), us.name(), us.url());
        });
        return answer;
    }

    /** What the source says it calls itself, and where it answers lookups (only if it offered them): taken, if it makes sense. */
    private void recordSource(InboundRelationshipRecord relationship, String body) {
        Delivery.Identity said;
        try {
            said = objectMapper.readValue(body, Delivery.Identity.class);
        } catch (RuntimeException e) {
            return; // a peer saying something this domain doesn't read: the status is still answered
        }
        String name = said.name() == null ? "" : said.name().strip();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) name = relationship.requesterName();
        String url = relationship.sourceUrl();
        if (relationship.lookupsOffered() && said.url() != null) {
            try {
                url = httpUrl(said.url());
            } catch (PeeringException e) {
                LOG.warn("'{}' said it answers lookups at '{}', which isn't an http(s) URL; still asking it at {}", relationship.requesterName(),
                        said.url(), url);
            }
        }
        if (store.recordSource(relationship.id(), name, url)) {
            LOG.info("Relationship {}: the source is now '{}'{} (was '{}'{})", relationship.id(), name, url == null ? "" : ", at " + url,
                    relationship.requesterName(), relationship.sourceUrl() == null ? "" : ", " + relationship.sourceUrl());
        }
    }

    /**
     * A change to what the relationship lends, proposed by its source: held, replacing any pending before it,
     * until an admin here decides. Only over an accepted relationship.
     *
     * @param relationship the relationship
     * @param body the change
     */
    public void receiveChange(InboundRelationshipRecord relationship, String body) {
        if (relationship.status() != InboundStatus.ACCEPTED) {
            throw new PeeringException(409, "This relationship is " + relationship.status().name().toLowerCase());
        }
        Delivery.ChangeRequest change;
        try {
            change = objectMapper.readValue(body, Delivery.ChangeRequest.class);
        } catch (RuntimeException e) {
            throw new PeeringException(400, "Not a change request");
        }
        if (change.changeId() == null || change.lends() == null || change.lends().isEmpty()) {
            throw new PeeringException(400, "A change needs an id and what the relationship would lend");
        }
        refuseCopiesUnlessHeld(self.current().map(PeeringSelfRecord::name).orElse("This domain"), change.lends());
        store.receiveProposal(relationship.id(), change.changeId(), change.lends());
        LOG.info("'{}' proposed a change to what relationship {} lends ({}): {}; pending an admin's decision", relationship.requesterName(),
                relationship.id(), change.changeId(), change.lends());
    }

    /** Refuses copies up front unless this domain can hold them (HeldCopies), before its admin is asked. */
    private void refuseCopiesUnlessHeld(String us, @Nullable java.util.List<Delivery.Lend> lends) {
        if (holdsCopies || lends == null) return;
        var copies = lends.stream().filter(l -> l.send() == Delivery.Send.MATERIALIZED).map(Delivery.Lend::type).toList();
        if (!copies.isEmpty()) {
            throw new PeeringException(422, us + " can't hold copies of what's lent to it, so it can't take "
                    + String.join(", ", copies) + " as copies. Lend " + (copies.size() == 1 ? "it" : "them") + " as placeholders instead.");
        }
    }
}
