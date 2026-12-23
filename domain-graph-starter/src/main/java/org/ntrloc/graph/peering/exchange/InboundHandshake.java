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

// The receiving side of a relationship (§2, §11.7). A request is unauthenticated by nature -- nothing is known about
// the sender yet -- so it proves only that the sender holds the key it sent (it's signed with it). It's held as
// pending, and nothing it carries is used, until an admin here accepts it, having checked the fingerprint with the
// requester's admin by some other means: that check is what establishes who the key belongs to. The id minted here is
// the relationship's from then on; a rejected or revoked relationship's id never works again (asking again mints a
// new one), so revoking also gives back everything received over it.
//
// Every request gets a key pair made here for this domain's side of the relationship (the target key), now rather
// than at acceptance, so the answer carries its public half and both admins can compare both fingerprints before
// deciding. Its private half signs everything this domain says over the relationship: its answers to the source
// (PeeringResponseSigning), which the source refuses unless they're signed with it, and its lookups, if the source
// offered them (§11.9). It stays as long as the relationship does, finished or not: a finished relationship's status
// is still answered, signed, so its source can trust that it's over.
//
// Names and URLs: a source's status check tells this domain what it calls itself now (and its URL, if it answers
// lookups), which is taken; the answer tells it the same of this domain (Delivery.Identity).
public class InboundHandshake {

    private static final Logger LOG = LoggerFactory.getLogger(InboundHandshake.class);
    private static final int MAX_NAME_LENGTH = PeeringSelfService.MAX_NAME_LENGTH;

    private final PeeringSelfService self;
    private final PeeringRelationshipService store;
    private final ObjectMapper objectMapper;
    private final boolean holdsCopies;
    private final TransactionTemplate transactions;

    /** Whether this domain can hold copies of what's lent to it: said in its answers, so a source offers only what it can take. */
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

    /** As receiveRequest, telling PeeringResponseSigning which relationship's key to sign the answer with. */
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

    /** The relationship a request is signed for, if it is: whatever its status (a pending one may ask how it stands). */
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

    // What the source says it calls itself, and where it answers lookups (only if it offered them): taken, if it makes sense.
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
     * A change to what the relationship lends, proposed by its source (§11.13): held, replacing any pending before it,
     * until an admin here decides. Only over an accepted relationship.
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

    // Copies are held only by a domain able to hold them (HeldCopies, materialized-proxies-design.md §9): one that isn't
    // says so up front, before anything's asked of its admin, rather than accepting what it would then refuse to apply.
    private void refuseCopiesUnlessHeld(String us, @Nullable java.util.List<Delivery.Lend> lends) {
        if (holdsCopies || lends == null) return;
        var copies = lends.stream().filter(l -> l.send() == Delivery.Send.MATERIALIZED).map(Delivery.Lend::type).toList();
        if (!copies.isEmpty()) {
            throw new PeeringException(422, us + " can't hold copies of what's lent to it, so it can't take "
                    + String.join(", ", copies) + " as copies. Lend " + (copies.size() == 1 ? "it" : "them") + " as placeholders instead.");
        }
    }
}
