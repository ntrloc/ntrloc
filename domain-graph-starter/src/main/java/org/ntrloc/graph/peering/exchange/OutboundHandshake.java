/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import org.ntrloc.graph.peering.exchange.outbound.OutboundStateStore;
import org.ntrloc.graph.peering.exchange.outbound.PeeringDispatcher;
import org.ntrloc.graph.peering.exchange.outbound.PeeringTypeLending;
import org.ntrloc.graph.configuration.peering.OutboundRelationshipRecord;
import org.ntrloc.graph.configuration.peering.PeeringLendingService;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore;
import org.ntrloc.graph.configuration.peering.PeeringSelfRecord;
import org.ntrloc.graph.configuration.peering.PeeringSelfService;
import java.net.URI;
import java.security.KeyPair;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.OutboundStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.lang.Nullable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

// The requesting side of a relationship (§2, §11.7). Asking: a key pair is made for this relationship alone, and the
// target is sent this domain's name and the public key, signed with the private one (which proves this domain holds it,
// not who this domain is -- that's what the fingerprint check between admins is for). The target answers with the id
// it minted for the relationship; from then on that id is how both sides refer to it.
//
// Learning the answer: the target never contacts this domain (only the source of a relationship initiates anything,
// §2), so this domain asks -- a signed status check, repeated while the request is pending, and now and then once
// it's accepted, to notice a revocation even when there's nothing to deliver. Once accepted, the types this domain
// lends are queued for the target. Once it's rejected or revoked -- final either way -- the private key is deleted and
// whatever was queued dropped; the relationship stays, as history.
//
// The target's key: the target answers a request with the public half of a key pair it made for the relationship, and
// signs that answer with it, and every answer after it (PeeringClient checks each one). Both fingerprints are
// compared by the admins before anyone accepts.
//
// Lookups (§11.9): the request may also let the target look up, live, what's sent over the relationship -- what makes
// an empty proxy worth having. It carries where this domain answers them (its URL, PeeringSelfService); the target signs
// its lookups with the same target key.
//
// Names and URLs: every status check tells the target what this domain calls itself now (and its URL, if it answers
// lookups), and the target's signed answer says the same of it, which this domain takes. So a change on either side
// reaches the other at its next check; one made here is checked at once, for every open relationship.
//
// Changing what's lent (§11.13): an accepted relationship's grants change by consensus. This domain proposes the new
// grants (checked as a request's are), the target's admin accepts or declines, and this domain learns which through the
// same status check -- asked as often as for a pending request while a change is pending. Once accepted, the proposal
// is the relationship's grants, and what's been sent is reconciled with them, through the delivery stream.
public class OutboundHandshake {

    private static final Logger LOG = LoggerFactory.getLogger(OutboundHandshake.class);

    private final PeeringLendingService lendingService;
    private final PeeringSelfService self;
    private final PeeringRelationshipService store;
    private final PeeringClient client;
    private final PeeringTypeLending lending;
    private final PeeringDispatcher dispatcher;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactions;
    private final OutboundStateStore peers;

    // Many collaborators by nature (java:S107): asking a peer for a relationship and keeping it in step spans the relationship, the lending, the client, delivery and state.
    @SuppressWarnings("java:S107")
    OutboundHandshake(PeeringSelfService self, PeeringRelationshipService store, PeeringClient client, PeeringTypeLending lending,
                          PeeringDispatcher dispatcher, ObjectMapper objectMapper, TransactionTemplate transactions, OutboundStateStore peers, PeeringLendingService lendingService) {
        this.lendingService = lendingService;
        this.peers = peers;
        this.self = self;
        this.store = store;
        this.client = client;
        this.lending = lending;
        this.dispatcher = dispatcher;
        this.objectMapper = objectMapper;
        this.transactions = transactions;
    }

    // Lookups are offered whenever a type is lent with access (§11.12): seeing its items here is what they're for.
    public OutboundRelationshipRecord request(String targetUrl, boolean lookupsAsked, List<Delivery.Lend> lends, UUID requestedBy) {
        String url = normalize(targetUrl);
        lendingService.validate(lends);
        boolean offerLookups = lookupsAsked || lends.stream().anyMatch(Delivery.Lend::accessible);
        PeeringSelfRecord us = self.require();
        if (!store.canKeepKeys()) {
            throw new PeeringException(400, "Peering needs graph.security.secret.key set on this server, to keep its keys");
        }
        KeyPair keys = RequestSigning.generateKeyPair();
        String publicKey = RequestSigning.encode(keys.getPublic());
        String body = objectMapper.writeValueAsString(new Delivery.RelationshipRequest(us.name(), publicKey,
                offerLookups ? us.url() : null, offerLookups, lends));
        PeeringClient.Unchecked unchecked;
        try {
            unchecked = client.postForKey(url, "/peering/v1/requests", RequestSigning.REQUEST_SUBJECT, keys.getPrivate(), body);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PeeringException(503, "Interrupted");
        } catch (Exception e) {
            throw new PeeringException(502, "Couldn't reach " + url + " (" + PeeringClient.describe(e) + ")", e);
        }
        PeeringClient.Response response = unchecked.response();
        if (response.status() == 404) {
            throw new PeeringException(502, url + " doesn't accept peering requests (is it an ntrloc domain?)");
        }
        if (!response.ok()) {
            throw new PeeringException(502, url + " refused the request: HTTP " + response.status() + " " + abbreviate(response.body()));
        }
        Delivery.RelationshipResponse answer;
        try {
            answer = objectMapper.readValue(response.body(), Delivery.RelationshipResponse.class);
        } catch (RuntimeException e) {
            throw new PeeringException(502, url + " answered, but not as an ntrloc peer would", e);
        }
        if (answer.relationshipId() == null || answer.name() == null) {
            throw new PeeringException(502, url + " answered without a relationship id");
        }
        // The answer carries the key it should be signed with: checked against it, it proves the answer is whole and
        // comes from whoever holds that key. Who that is, the admins settle by comparing its fingerprint.
        java.security.PublicKey targetKey;
        try {
            targetKey = RequestSigning.decodePublicKey(answer.targetPublicKey() == null ? "" : answer.targetPublicKey());
            unchecked.verifiedWith(targetKey);
        } catch (IllegalArgumentException | PeeringClient.UnverifiedResponse e) {
            throw new PeeringException(502, url + " answered without a usable key of its own: " + e.getMessage());
        }
        String targetPublicKey = RequestSigning.encode(targetKey);
        String targetFingerprint = RequestSigning.fingerprint(targetKey);
        PeeringRelationshipStore.NewOutbound outbound = new PeeringRelationshipStore.NewOutbound(answer.relationshipId(), url, answer.name(),
                RequestSigning.encode(keys.getPrivate()), publicKey, RequestSigning.fingerprint(keys.getPublic()), OutboundStatus.REQUESTED,
                requestedBy, offerLookups, targetPublicKey, targetFingerprint, lends);
        transactions.executeWithoutResult(_ -> {
            store.insertOutbound(outbound);
            store.recordHoldsCopies(answer.relationshipId(), answer.holdsCopies());
            store.recordToldTarget(answer.relationshipId(), us.name(), offerLookups ? us.url() : null);
        });
        LOG.info("Asked {} ({}) for a relationship; it's {}, fingerprint {}", answer.name(), url, answer.relationshipId(),
                RequestSigning.fingerprint(keys.getPublic()));
        return store.outbound(answer.relationshipId()).orElseThrow();
    }

    /**
     * What a domain says of itself before any relationship (Delivery.About): unsigned, so only a hint for this domain's
     * screen. Empty if it can't be reached or doesn't say (not a peer, or one too old to).
     */
    public Optional<Delivery.About> about(String targetUrl) {
        String url = normalize(targetUrl);
        try {
            PeeringClient.Response response = client.get(url, "/peering/v1/about");
            if (!response.ok()) return Optional.empty();
            Delivery.About about = objectMapper.readValue(response.body(), Delivery.About.class);
            return about.name() == null ? Optional.empty() : Optional.of(about);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /** Proposes new grants for an accepted relationship (§11.13); nothing changes until the target accepts them. */
    public OutboundRelationshipRecord propose(UUID relationshipId, List<Delivery.Lend> lends, UUID proposedBy) {
        OutboundRelationshipRecord relationship = store.outbound(relationshipId)
                .orElseThrow(() -> new PeeringException(404, "No relationship " + relationshipId));
        if (relationship.status() != OutboundStatus.ACCEPTED) {
            throw new PeeringException(409, "The relationship with " + relationship.targetName() + " is "
                    + relationship.status().name().toLowerCase() + ", so what it lends can't be changed");
        }
        lendingService.validate(lends);
        if (lends.isEmpty()) throw new PeeringException(400, "Lend something; to end the relationship, " + relationship.targetName() + " revokes it");
        if (Boolean.FALSE.equals(relationship.targetHoldsCopies()) && lends.stream().anyMatch(l -> l.send() == Delivery.Send.MATERIALIZED)) {
            throw new PeeringException(400, relationship.targetName() + " can't hold copies of what's lent to it; lend to it as placeholders instead");
        }
        if (!relationship.lookupsOffered() && lends.stream().anyMatch(Delivery.Lend::accessible)) {
            throw new PeeringException(400, "This relationship was asked for without lookups, so nothing over it can be seen; ask for a new one");
        }
        if (sameGrants(lends, lendingService.lendsOf(relationshipId))) throw new PeeringException(400, "That's what it lends already");
        UUID changeId = UUID.randomUUID();
        String body = objectMapper.writeValueAsString(new Delivery.ChangeRequest(changeId, lends));
        PeeringClient.Response response;
        try {
            response = client.post(relationship.targetUrl(), "/peering/v1/changes", relationshipId.toString(),
                    RequestSigning.decodePrivateKey(store.privateKey(relationship)), targetKey(relationship), body);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PeeringException(503, "Interrupted");
        } catch (Exception e) {
            throw new PeeringException(502, "Couldn't reach " + relationship.targetUrl() + " (" + PeeringClient.describe(e) + ")", e);
        }
        if (!response.ok()) {
            throw new PeeringException(502, relationship.targetName() + " refused the change: HTTP " + response.status() + " " + abbreviate(response.body()));
        }
        store.propose(relationshipId, changeId, lends, proposedBy);
        LOG.info("Proposed a change to what relationship {} with {} lends ({}); pending their decision", relationshipId,
                relationship.targetName(), changeId);
        return store.outbound(relationshipId).orElseThrow();
    }

    private static boolean sameGrants(List<Delivery.Lend> a, List<Delivery.Lend> b) {
        java.util.function.Function<List<Delivery.Lend>, java.util.Set<String>> key = lends -> lends.stream()
                .map(l -> l.type() + "/" + l.send() + "/" + l.accessible()).collect(java.util.stream.Collectors.toSet());
        return key.apply(a).equals(key.apply(b));
    }

    /** Asks the target for the relationship's status and records it; acceptance starts lending. */
    public OutboundRelationshipRecord check(UUID relationshipId) {
        OutboundRelationshipRecord relationship = store.outbound(relationshipId)
                .orElseThrow(() -> new PeeringException(404, "No relationship " + relationshipId));
        if (relationship.status().finished()) return relationship; // final: nothing more to learn, and no key to ask with
        Delivery.Identity told = toldOf(relationship);
        StatusAnswer answer = askStatus(relationship, told);
        boolean accepted = Boolean.TRUE.equals(transactions.execute(_ -> recordAnswer(relationship, answer, told)));
        if (accepted) dispatcher.nudge();
        if (answer.status() != null && answer.status().finished()) dispatcher.forget(relationshipId);
        return store.outbound(relationshipId).orElseThrow();
    }

    // What the target said of the relationship: its status, or why it couldn't be learned; and the rest of its answer.
    private record StatusAnswer(@Nullable OutboundStatus status, @Nullable String error, Map<?, ?> answered) {
        @Nullable Boolean holdsCopies() {
            Object holds = answered.get("holdsCopies");
            return holds == null ? null : Boolean.valueOf(String.valueOf(holds));
        }

        @Nullable String said(String key) {
            Object value = answered.get(key);
            return value == null ? null : String.valueOf(value);
        }
    }

    // This domain as told to the target: its URL only if it answers lookups there. Empty if it has none to tell.
    private Delivery.Identity toldOf(OutboundRelationshipRecord relationship) {
        return self.current().map(us -> new Delivery.Identity(us.name(), relationship.lookupsOffered() ? us.url() : null))
                .orElse(new Delivery.Identity(null, null));
    }

    private StatusAnswer askStatus(OutboundRelationshipRecord relationship, Delivery.Identity told) {
        try {
            String body = told.name() == null ? "" : objectMapper.writeValueAsString(told);
            PeeringClient.Response response = client.post(relationship.targetUrl(), "/peering/v1/status", relationship.relationshipId().toString(),
                    RequestSigning.decodePrivateKey(store.privateKey(relationship)), targetKey(relationship), body);
            if (response.status() == 401) return new StatusAnswer(null, "The target doesn't recognize this relationship or its key", Map.of());
            if (!response.ok()) return new StatusAnswer(null, "HTTP " + response.status() + " " + abbreviate(response.body()), Map.of());
            Map<?, ?> answered = objectMapper.readValue(response.body(), Map.class);
            String status = String.valueOf(answered.get("status"));
            return new StatusAnswer("PENDING".equals(status) ? OutboundStatus.REQUESTED : OutboundStatus.valueOf(status), null, answered);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new StatusAnswer(null, "Interrupted", Map.of());
        } catch (Exception e) {
            return new StatusAnswer(null, PeeringClient.describe(e), Map.of());
        }
    }

    // Records the answer; true if there's something new to deliver (just accepted, or a change accepted).
    private boolean recordAnswer(OutboundRelationshipRecord relationship, StatusAnswer answer, Delivery.Identity told) {
        UUID relationshipId = relationship.relationshipId();
        OutboundStatus status = answer.status();
        boolean changed = store.recordStatus(relationshipId, status);
        peers.recordCheck(relationshipId, answer.error());
        if (status == null) return false;
        store.recordHoldsCopies(relationshipId, answer.holdsCopies());
        if (told.name() != null) store.recordToldTarget(relationshipId, told.name(), told.url());
        recordTarget(relationship, answer.said("name"), answer.said("url"));
        if (changed) LOG.info("Relationship {} with {} is now {}", relationshipId, relationship.targetName(), status);
        if (changed && status == OutboundStatus.ACCEPTED) {
            lending.lendOver(relationshipId);
            return true;
        }
        if (changed && status.finished()) transactions.executeWithoutResult(_ -> store.finishOutbound(relationshipId));
        return status == OutboundStatus.ACCEPTED && learnDecision(relationship, answer.answered());
    }

    // What the target says it calls itself, and where it's reached, now: taken, if it's said and makes sense.
    private void recordTarget(OutboundRelationshipRecord relationship, @Nullable String name, @Nullable String url) {
        String newName = name == null || name.isBlank() || name.strip().length() > PeeringSelfService.MAX_NAME_LENGTH ? relationship.targetName() : name.strip();
        String newUrl = relationship.targetUrl();
        if (url != null) {
            try {
                newUrl = normalize(url);
            } catch (PeeringException e) {
                LOG.warn("{} said it's reached at '{}', which isn't an http(s) URL; still reaching it at {}", relationship.targetName(), url, newUrl);
            }
        }
        if (store.recordTarget(relationship.relationshipId(), newName, newUrl)) {
            LOG.info("Relationship {}: the target is now '{}', reached at {} (was '{}', {})", relationship.relationshipId(), newName, newUrl,
                    relationship.targetName(), relationship.targetUrl());
        }
    }

    // A new name or URL here: every open relationship's target hears it now, not at its next check. Off the admin's
    // request, since each is a round trip to a peer.
    @EventListener
    void onSelfChanged(PeeringSelfService.Changed changed) {
        Thread.ofVirtual().name("peering-identity").start(this::checkOpen);
    }

    private void checkOpen() {
        for (OutboundStatus status : List.of(OutboundStatus.REQUESTED, OutboundStatus.ACCEPTED)) {
            store.outbound(status).forEach(r -> {
                try {
                    check(r.relationshipId());
                } catch (RuntimeException e) {
                    LOG.warn("Couldn't tell {} this domain's new name or URL: {}", r.targetName(), e.getMessage());
                }
            });
        }
    }

    // The target's decision on the change pending, if it's made one (§11.13). Accepted: the change is the relationship's
    // grants, and what's been sent is reconciled with them. True if there's something new to deliver.
    private boolean learnDecision(OutboundRelationshipRecord relationship, Map<?, ?> answer) {
        var proposal = relationship.proposal();
        if (proposal == null || proposal.status() != PeeringRelationshipStore.ProposalStatus.PENDING) return false;
        if (!proposal.id().toString().equals(String.valueOf(answer.get("changeId")))) return false;
        String decided = String.valueOf(answer.get("change"));
        if ("DECLINED".equals(decided)) {
            store.changeDeclined(relationship.relationshipId(), proposal.id());
            LOG.info("{} declined the change to relationship {} ({})", relationship.targetName(), relationship.relationshipId(), proposal.id());
            return false;
        }
        if ("ACCEPTED".equals(decided) && store.changeAccepted(relationship.relationshipId(), proposal.id())) {
            LOG.info("{} accepted the change to relationship {} ({}); lending {}", relationship.targetName(), relationship.relationshipId(),
                    proposal.id(), proposal.lends());
            lending.lendOver(relationship.relationshipId());
            return true;
        }
        return false;
    }

    // Pending requests, and accepted relationships with a change pending: both await a decision there.
    @Scheduled(fixedDelayString = "${ntrloc.peering.request-poll-interval:5000}")
    void checkRequested() {
        store.outbound(OutboundStatus.REQUESTED).forEach(r -> check(r.relationshipId()));
        store.outbound(OutboundStatus.ACCEPTED).stream()
                .filter(r -> r.proposal() != null && r.proposal().status() == PeeringRelationshipStore.ProposalStatus.PENDING)
                .forEach(r -> check(r.relationshipId()));
    }

    @Scheduled(fixedDelayString = "${ntrloc.peering.accepted-poll-interval:60000}")
    void checkAccepted() {
        store.outbound(OutboundStatus.ACCEPTED).forEach(r -> check(r.relationshipId()));
    }

    /** An http(s) URL, without trailing slashes; a 400 PeeringException if it isn't one. */
    public static String normalize(String url) {
        String trimmed = url == null ? "" : withoutTrailingSlashes(url.strip());
        try {
            URI uri = URI.create(trimmed);
            if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) || uri.getHost() == null) throw new IllegalArgumentException();
            return trimmed;
        } catch (IllegalArgumentException e) {
            throw new PeeringException(400, "Not an http(s) URL: " + url);
        }
    }

    /** The key the target signs with: every answer it gives over this relationship is checked against it. */
    public static java.security.PublicKey targetKey(OutboundRelationshipRecord relationship) {
        if (relationship.targetPublicKey() == null) {
            throw new IllegalStateException("Relationship " + relationship.relationshipId() + " has no target key to check answers with");
        }
        return RequestSigning.decodePublicKey(relationship.targetPublicKey());
    }

    public static String abbreviate(String s) {
        if (s == null) return "";
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }

    static String withoutTrailingSlashes(String url) {
        int end = url.length();
        while (end > 0 && url.charAt(end - 1) == '/') end--;
        return url.substring(0, end);
    }
}
