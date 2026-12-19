package org.ntrloc.peering;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.ntrloc.graph.peering.ProxyReceiver;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.ntrloc.peering.PeeringRelationshipStore.Inbound;
import org.ntrloc.peering.PeeringRelationshipStore.Outbound;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// The Peering screen's API (admins only): this domain's relationships in both directions, asking for one, deciding on
// those asked of it, and revoking (which gives back everything received; see what first). Private keys never leave
// the store through here.
@RestController
@ConditionalOnProperty(prefix = "ntrloc.peering", name = "domain")
@RequestMapping("/api/admin/peering")
class PeeringAdminController {

    /** lendable: this domain's own types, to choose what a new relationship lends (§11.12). */
    // broughtByCopies: what lending a type as copies brings with it (its supertypes, then traits), for types that bring something.
    record Overview(String domain, @Nullable String url, List<String> lendable, Map<String, PeeringTypeLending.Brought> broughtByCopies,
                    List<OutboundView> outbound, List<InboundView> inbound) {
    }

    record OutboundView(UUID relationshipId, String targetName, String targetUrl, String fingerprint, String status, Instant requestedAt,
                        @Nullable String requestedBy, Instant statusChangedAt, @Nullable Instant lastCheckedAt, @Nullable String lastCheckError,
                        boolean lookupsOffered, @Nullable String targetFingerprint, List<Delivery.Lend> lends,
                        @Nullable PeeringRelationshipStore.Proposal proposal, @Nullable Boolean targetHoldsCopies) {
        static OutboundView of(Outbound o, List<Delivery.Lend> lends) {
            return new OutboundView(o.relationshipId(), o.targetName(), o.targetUrl(), o.fingerprint(), o.status().name(), o.requestedAt(),
                    o.requestedByName(), o.statusChangedAt(), o.lastCheckedAt(), o.lastCheckError(), o.lookupsOffered(), o.targetFingerprint(),
                    lends, o.proposal(), o.targetHoldsCopies());
        }
    }

    record InboundView(UUID relationshipId, String requesterName, String fingerprint, String status, Instant requestedAt,
                       @Nullable Instant decidedAt, @Nullable String decidedBy, long lastAppliedSequence, @Nullable Instant lastReceivedAt,
                       boolean lookupsOffered, @Nullable String sourceUrl, @Nullable String targetFingerprint,
                       @Nullable List<Delivery.Lend> lends, @Nullable PeeringRelationshipStore.Proposal proposal,
                       List<PeeringRelationshipStore.ChangeHere> changesHere) {
        static InboundView of(Inbound i, @Nullable List<Delivery.Lend> lends, List<PeeringRelationshipStore.ChangeHere> changesHere) {
            return new InboundView(i.id(), i.requesterName(), i.fingerprint(), i.status().name(), i.requestedAt(), i.decidedAt(),
                    i.decidedByName(), i.lastAppliedSequence(), i.lastReceivedAt(), i.lookupsOffered(), i.sourceUrl(), i.targetFingerprint(),
                    lends, i.proposal(), changesHere);
        }
    }

    /** lookups: whether the target may look up what's sent (§11.9); offered unless asked not to. */
    record NewRelationship(String url, @Nullable Boolean lookups, @Nullable List<Delivery.Lend> lends) {
    }

    private final PeeringProperties properties;
    private final PeeringRelationshipStore store;
    private final OutboundRelationships outbound;
    private final InboundRelationships inbound;
    private final ExternalPrincipalResolver principalResolver;
    private final PeeringTypeLending lending;

    PeeringAdminController(PeeringProperties properties, PeeringRelationshipStore store, OutboundRelationships outbound,
                           InboundRelationships inbound, ExternalPrincipalResolver principalResolver, PeeringTypeLending lending) {
        this.lending = lending;
        this.properties = properties;
        this.store = store;
        this.outbound = outbound;
        this.inbound = inbound;
        this.principalResolver = principalResolver;
    }

    @GetMapping
    Overview overview(Authentication authentication) {
        admin(authentication);
        return new Overview(properties.domain(), properties.url(), lending.lendable(), lending.broughtByCopies(), store.outbound().stream().map(this::outboundView).toList(),
                store.inbound().stream().map(this::inboundView).toList());
    }

    /**
     * This domain, as peering knows it: its name and whether it can hold copies. Cheap: the admin UI asks it at startup to
     * know whether peering is on (it's there only when it is) and so whether to offer the Peering screen.
     */
    @GetMapping("/self")
    Delivery.About self(Authentication authentication) {
        admin(authentication);
        return new Delivery.About(properties.domain(), inbound.holdsCopies());
    }

    @PostMapping("/outbound")
    ResponseEntity<OutboundView> request(@RequestBody NewRelationship request, Authentication authentication) {
        NtrlocPrincipal admin = admin(authentication);
        return ResponseEntity.status(201).body(outboundView(outbound.request(request.url(), !Boolean.FALSE.equals(request.lookups()),
                request.lends() == null ? List.of() : request.lends(), admin.id())));
    }

    /**
     * What another domain says of itself, before asking it for a relationship: its name and whether it can hold copies.
     * Unsigned, so only a hint for the screen; 404 if it can't be reached or doesn't say.
     */
    @GetMapping("/about")
    ResponseEntity<Delivery.About> about(@org.springframework.web.bind.annotation.RequestParam String url, Authentication authentication) {
        admin(authentication);
        return outbound.about(url).map(ResponseEntity::ok).orElse(ResponseEntity.notFound().build());
    }

    record Change(List<Delivery.Lend> lends) {
    }

    /** Proposes new grants for an accepted relationship (§11.13); the target's admin decides. */
    @PostMapping("/outbound/{relationshipId}/change")
    OutboundView propose(@PathVariable UUID relationshipId, @RequestBody Change change, Authentication authentication) {
        NtrlocPrincipal admin = admin(authentication);
        return outboundView(outbound.propose(relationshipId, change.lends() == null ? List.of() : change.lends(), admin.id()));
    }

    @PostMapping("/outbound/{relationshipId}/check")
    OutboundView check(@PathVariable UUID relationshipId, Authentication authentication) {
        admin(authentication);
        return outboundView(outbound.check(relationshipId));
    }

    @PostMapping("/inbound/{relationshipId}/accept")
    InboundView accept(@PathVariable UUID relationshipId, Authentication authentication) {
        return inboundView(inbound.accept(relationshipId, admin(authentication).id()));
    }

    @PostMapping("/inbound/{relationshipId}/reject")
    InboundView reject(@PathVariable UUID relationshipId, Authentication authentication) {
        return inboundView(inbound.reject(relationshipId, admin(authentication).id()));
    }

    @PostMapping("/inbound/{relationshipId}/change/accept")
    InboundView acceptChange(@PathVariable UUID relationshipId, Authentication authentication) {
        return inboundView(inbound.decideChange(relationshipId, true, admin(authentication).id()));
    }

    @PostMapping("/inbound/{relationshipId}/change/decline")
    InboundView declineChange(@PathVariable UUID relationshipId, Authentication authentication) {
        return inboundView(inbound.decideChange(relationshipId, false, admin(authentication).id()));
    }

    /** What revoking would remove, for the confirmation an admin is asked. */
    @GetMapping("/inbound/{relationshipId}/revocation")
    ProxyReceiver.Release revocation(@PathVariable UUID relationshipId, Authentication authentication) {
        admin(authentication);
        return inbound.revocationPreview(relationshipId);
    }

    record RevokedView(InboundView relationship, ProxyReceiver.Release released) {
    }

    @PostMapping("/inbound/{relationshipId}/revoke")
    RevokedView revoke(@PathVariable UUID relationshipId, Authentication authentication) {
        var revoked = inbound.revoke(relationshipId, admin(authentication));
        return new RevokedView(inboundView(revoked.relationship()), revoked.released());
    }

    // An accepted relationship's grants as in force here; a pending one's as asked for.
    private InboundView inboundView(Inbound i) {
        return InboundView.of(i, i.status() == PeeringRelationshipStore.InboundStatus.ACCEPTED ? inbound.lendsInForce(i) : i.lends(),
                store.changesHere(i.id(), 20));
    }

    private OutboundView outboundView(Outbound o) {
        return OutboundView.of(o, lending.lendsOf(o.relationshipId()));
    }

    private NtrlocPrincipal admin(Authentication authentication) {
        NtrlocPrincipal principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) throw new PeeringException(403, "Peering is managed by admins");
        return principal;
    }

    @ExceptionHandler(PeeringException.class)
    ResponseEntity<Map<String, String>> failed(PeeringException e) {
        return ResponseEntity.status(e.status()).body(Map.of("message", e.getMessage()));
    }
}
