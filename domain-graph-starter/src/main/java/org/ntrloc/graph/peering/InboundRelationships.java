package org.ntrloc.graph.peering;

import java.net.URI;
import java.security.KeyPair;
import java.security.PublicKey;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.ntrloc.graph.peering.PeeringRelationshipStore.Inbound;
import org.ntrloc.graph.peering.PeeringRelationshipStore.InboundStatus;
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
class InboundRelationships {

    private static final String NO_RELATIONSHIP = "No relationship ";

    private static final Logger LOG = LoggerFactory.getLogger(InboundRelationships.class);
    private static final int MAX_NAME_LENGTH = 200;

    private final PeeringProperties properties;
    private final PeeringRelationshipStore store;
    private final ProxyReceiver receiver;
    private final ObjectMapper objectMapper;
    private final PeeringOrigins origins;
    private final SchemaService schemaService;
    private final boolean holdsCopies;
    private final TransactionTemplate transactions;

    /** Whether this domain can hold copies of what's lent to it: said in its answers, so a source offers only what it can take. */
    boolean holdsCopies() {
        return holdsCopies;
    }

    InboundRelationships(PeeringProperties properties, PeeringRelationshipStore store, ProxyReceiver receiver, ObjectMapper objectMapper,
                         PeeringOrigins origins, SchemaService schemaService, boolean holdsCopies, TransactionTemplate transactions) {
        this.holdsCopies = holdsCopies;
        this.transactions = transactions;
        this.origins = origins;
        this.schemaService = schemaService;
        this.properties = properties;
        this.store = store;
        this.receiver = receiver;
        this.objectMapper = objectMapper;
    }

    Delivery.RelationshipResponse receiveRequest(String body, long timestamp, String signature) {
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
        refuseCopiesUnlessHeld(request.lends());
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
        UUID id = transactions.execute(_ -> store.insertInbound(inbound));
        LOG.info("Relationship requested by '{}': {}, fingerprint {} (ours {}){}; pending an admin's decision", name, id, fingerprint,
                targetFingerprint, sourceUrl == null ? "" : ", offering lookups at " + sourceUrl);
        return new Delivery.RelationshipResponse(id, properties.domain(), InboundStatus.PENDING.name(), targetPublic, holdsCopies);
    }

    /** As receiveRequest, telling PeeringResponseSigning which relationship's key to sign the answer with. */
    Delivery.RelationshipResponse receiveRequest(String body, long timestamp, String signature, jakarta.servlet.http.HttpServletRequest http) {
        Delivery.RelationshipResponse answer = receiveRequest(body, timestamp, signature);
        http.setAttribute(PeeringResponseSigning.RESPONDING_FOR, answer.relationshipId());
        return answer;
    }

    private static String httpUrl(@Nullable String url) {
        String trimmed = url == null ? "" : OutboundRelationships.withoutTrailingSlashes(url.strip());
        try {
            URI uri = URI.create(trimmed);
            if (("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && uri.getHost() != null) return trimmed;
        } catch (IllegalArgumentException e) {
            // falls through
        }
        throw new PeeringException(400, "A request offering lookups needs the http(s) URL they're answered at");
    }

    /** The relationship a request is signed for, if it is: whatever its status (a pending one may ask how it stands). */
    Optional<Inbound> authenticate(String relationshipId, long timestamp, String body, String signature) {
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
     * A change to what the relationship lends, proposed by its source (§11.13): held, replacing any pending before it,
     * until an admin here decides. Only over an accepted relationship.
     */
    void receiveChange(Inbound relationship, String body) {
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
        refuseCopiesUnlessHeld(change.lends());
        store.receiveProposal(relationship.id(), change.changeId(), change.lends());
        LOG.info("'{}' proposed a change to what relationship {} lends ({}): {}; pending an admin's decision", relationship.requesterName(),
                relationship.id(), change.changeId(), change.lends());
    }

    // Copies are held only by a domain able to hold them (HeldCopies, materialized-proxies-design.md §9): one that isn't
    // says so up front, before anything's asked of its admin, rather than accepting what it would then refuse to apply.
    private void refuseCopiesUnlessHeld(@Nullable java.util.List<Delivery.Lend> lends) {
        if (holdsCopies || lends == null) return;
        var copies = lends.stream().filter(l -> l.send() == Delivery.Send.MATERIALIZED).map(Delivery.Lend::type).toList();
        if (!copies.isEmpty()) {
            throw new PeeringException(422, properties.domain() + " can't hold copies of what's lent to it, so it can't take "
                    + String.join(", ", copies) + " as copies. Lend " + (copies.size() == 1 ? "it" : "them") + " as placeholders instead.");
        }
    }

    /**
     * Accepts or declines the change pending (§11.13). Accepted, its grants are the relationship's here at once; what
     * they withdraw is removed as the source's deliveries say, in order with everything sent before.
     */
    Inbound decideChange(UUID id, boolean accept, UUID by) {
        Inbound current = store.inbound(id).orElseThrow(() -> new PeeringException(404, NO_RELATIONSHIP + id));
        if (current.status() != InboundStatus.ACCEPTED || !store.decideProposal(id, accept, by)) {
            throw new PeeringException(409, "There's no change pending for the relationship with " + current.requesterName());
        }
        LOG.info("Change to relationship {} with '{}' {}", id, current.requesterName(), accept ? "accepted" : "declined");
        return store.inbound(id).orElseThrow();
    }

    /**
     * What the relationship lends, in §11.12's terms. One asked for before them (types with links to follow, or no choice
     * at all) says nothing of the types its links reach, which only the source knows: it's read from what's held here,
     * each lent type as what it's held as.
     */
    java.util.List<Delivery.Lend> lendsInForce(Inbound relationship) {
        var lends = relationship.lends();
        if (lends != null && lends.stream().noneMatch(Delivery.Lend::legacy)) return lends;
        var held = origins.lentTypesFrom(relationship.id().toString());
        return schemaService.getAdminSchema().items().stream().filter(t -> held.contains(t.id()))
                .map(t -> new Delivery.Lend(t.name(), heldAs(t.id()), true))
                .toList();
    }

    private Delivery.Send heldAs(UUID typeId) {
        if (origins.isReferenced(typeId)) return Delivery.Send.NONE;
        return origins.isMaterialized(typeId) ? Delivery.Send.MATERIALIZED : Delivery.Send.PLACEHOLDER;
    }

    Inbound accept(UUID id, UUID by) {
        return decide(id, InboundStatus.PENDING, InboundStatus.ACCEPTED, by);
    }

    Inbound reject(UUID id, UUID by) {
        return decide(id, InboundStatus.PENDING, InboundStatus.REJECTED, by);
    }

    /** What revoking would remove: everything received over the relationship (§11.8). */
    ProxyReceiver.Release revocationPreview(UUID id) {
        store.inbound(id).orElseThrow(() -> new PeeringException(404, NO_RELATIONSHIP + id));
        return receiver.preview(id.toString());
    }

    /**
     * Ends the relationship, and gives back everything received over it (§11.8): revoking is final, so nothing received
     * over it can ever be used again. It's marked revoked first, so deliveries are refused from that moment; then
     * proxies, the links to them and the lent types go, as by.
     */
    Revoked revoke(UUID id, NtrlocPrincipal by) {
        Inbound revoked = decide(id, InboundStatus.ACCEPTED, InboundStatus.REVOKED, by.id());
        ProxyReceiver.Release released = release(revoked, by);
        return new Revoked(store.inbound(id).orElseThrow(), released);
    }

    record Revoked(Inbound relationship, ProxyReceiver.Release released) {
    }

    /** Gives back what was received over a revoked relationship; safe to repeat, so it also finishes an interrupted one. */
    ProxyReceiver.Release release(Inbound relationship, NtrlocPrincipal by) {
        ProxyReceiver.Release released = receiver.release(relationship.id().toString(), by);
        if (!released.isEmpty()) {
            LOG.info("Released what was received over {} from '{}': {} proxies, {} links, types {}", relationship.id(),
                    relationship.requesterName(), released.proxies(), released.links(), released.types());
        }
        return released;
    }

    private Inbound decide(UUID id, InboundStatus from, InboundStatus to, UUID by) {
        Inbound current = store.inbound(id).orElseThrow(() -> new PeeringException(404, NO_RELATIONSHIP + id));
        if (!store.decide(id, from, to, by)) {
            throw new PeeringException(409, "The relationship with " + current.requesterName() + " is " + current.status().name().toLowerCase()
                    + ", so it can't be made " + to.name().toLowerCase());
        }
        LOG.info("Relationship {} with '{}' is now {}", id, current.requesterName(), to);
        return store.inbound(id).orElseThrow();
    }
}
