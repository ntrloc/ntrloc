package org.ntrloc.peering;

import java.time.Instant;
import java.util.List;
import org.ntrloc.graph.peering.PeeringOrigins;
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
                    List<OutboundView> outbound, List<InboundView> inbound, @Nullable PeeringMaintenance.Notice maintenance) {
    }

    /** A peer nothing can be sent to now (§3.3 of the operational problems design): why, since when, and when it's next tried. */
    record PeerView(String state, Instant since, @Nullable String observed, @Nullable String detail, @Nullable Instant maintenanceUntil,
                    @Nullable String maintenanceNote, Instant nextTry) {
        static PeerView of(PeerStates.PeerState s) {
            return new PeerView(s.state().name(), s.since(), s.observed() == null ? null : s.observed().name(), s.detail(), s.maintenanceUntil(),
                    s.maintenanceNote(), s.nextProbeAt());
        }
    }

    /** Taking peering down here for maintenance: until when, if known, and why, both told to peers. */
    record Maintenance(@Nullable Instant until, @Nullable String note) {
    }

    record OutboundView(UUID relationshipId, String targetName, String targetUrl, String fingerprint, String status, Instant requestedAt,
                        @Nullable String requestedBy, Instant statusChangedAt, @Nullable Instant lastCheckedAt, @Nullable String lastCheckError,
                        boolean lookupsOffered, @Nullable String targetFingerprint, List<Delivery.Lend> lends,
                        @Nullable PeeringRelationshipStore.Proposal proposal, @Nullable Boolean targetHoldsCopies,
                        @Nullable PeerView peer, long waiting, @Nullable ProblemsPointer problems) {
        static OutboundView of(Outbound o, List<Delivery.Lend> lends, @Nullable PeerView peer, long waiting, @Nullable ProblemsPointer problems) {
            return new OutboundView(o.relationshipId(), o.targetName(), o.targetUrl(), o.fingerprint(), o.status().name(), o.requestedAt(),
                    o.requestedByName(), o.statusChangedAt(), o.lastCheckedAt(), o.lastCheckError(), o.lookupsOffered(), o.targetFingerprint(),
                    lends, o.proposal(), o.targetHoldsCopies(), peer, waiting, problems);
        }
    }

    record InboundView(UUID relationshipId, String requesterName, String fingerprint, String status, Instant requestedAt,
                       @Nullable Instant decidedAt, @Nullable String decidedBy, long lastAppliedSequence, @Nullable Instant lastReceivedAt,
                       boolean lookupsOffered, @Nullable String sourceUrl, @Nullable String targetFingerprint,
                       @Nullable List<Delivery.Lend> lends, @Nullable PeeringRelationshipStore.Proposal proposal,
                       List<PeeringRelationshipStore.ChangeHere> changesHere, @Nullable Arriving arriving,
                       @Nullable ProblemsPointer problems) {
        static InboundView of(Inbound i, @Nullable List<Delivery.Lend> lends, List<PeeringRelationshipStore.ChangeHere> changesHere,
                              @Nullable Arriving arriving, @Nullable ProblemsPointer problems) {
            return new InboundView(i.id(), i.requesterName(), i.fingerprint(), i.status().name(), i.requestedAt(), i.decidedAt(),
                    i.decidedByName(), i.lastAppliedSequence(), i.lastReceivedAt(), i.lookupsOffered(), i.sourceUrl(), i.targetFingerprint(),
                    lends, i.proposal(), changesHere, arriving, problems);
        }
    }

    /**
     * The Peering screen's pointer to the Problems card (operational problems §3.9): a relationship's problems there,
     * by how much they ask (alerts: something wrong; notices: something to know), and the first alert's headline. The
     * screen says so and points to them; it doesn't repeat them.
     */
    record ProblemsPointer(int alerts, int notices, @Nullable String headline) {
    }

    /**
     * Copies arriving from the source, not shown to users until all of each has (operational problems §3.7): how many,
     * and since when the oldest has been waiting.
     */
    record Arriving(int items, Instant since) {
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
    private final PeerStates peers;
    private final PeeringOutbox outbox;
    private final PeeringMaintenance maintenance;
    private final PeeringDispatcher dispatcher;
    private final PeeringOrigins origins;
    private final PeeringProblems problems;
    private final org.ntrloc.graph.db.partition.register.WithheldItems withheld;

    PeeringAdminController(PeeringProperties properties, PeeringRelationshipStore store, OutboundRelationships outbound,
                           InboundRelationships inbound, ExternalPrincipalResolver principalResolver, PeeringTypeLending lending,
                           PeerStates peers, PeeringOutbox outbox, PeeringMaintenance maintenance, PeeringDispatcher dispatcher,
                           PeeringOrigins origins, org.ntrloc.graph.db.partition.register.WithheldItems withheld, PeeringProblems problems) {
        this.problems = problems;
        this.origins = origins;
        this.withheld = withheld;
        this.lending = lending;
        this.peers = peers;
        this.outbox = outbox;
        this.maintenance = maintenance;
        this.dispatcher = dispatcher;
        this.properties = properties;
        this.store = store;
        this.outbound = outbound;
        this.inbound = inbound;
        this.principalResolver = principalResolver;
    }

    @GetMapping
    Overview overview(Authentication authentication) {
        admin(authentication);
        var pointers = pointers();
        return new Overview(properties.domain(), properties.url(), lending.lendable(), lending.broughtByCopies(),
                store.outbound().stream().map(o -> outboundView(o, pointers)).toList(), inboundViews(store.inbound(), pointers),
                maintenance.current().orElse(null));
    }

    // Each relationship's problems, by how much they ask; the first alert's headline.
    private Map<UUID, ProblemsPointer> pointers() {
        Map<UUID, ProblemsPointer> byRelationship = new java.util.HashMap<>();
        for (var problem : problems.current()) {
            boolean alert = problem.severity() == org.ntrloc.graph.problems.OperationalProblem.Severity.ALERT;
            byRelationship.merge(problem.peer().relationshipId(),
                    new ProblemsPointer(alert ? 1 : 0, alert ? 0 : 1, alert ? problem.view().summary() : null),
                    (a, b) -> new ProblemsPointer(a.alerts() + b.alerts(), a.notices() + b.notices(), a.headline() != null ? a.headline() : b.headline()));
        }
        return byRelationship;
    }

    // Each relationship's copies arriving, read once for all.
    private List<InboundView> inboundViews(List<Inbound> all, Map<UUID, ProblemsPointer> pointers) {
        var arriving = withheld.all(org.ntrloc.graph.db.partition.register.WithheldItems.ARRIVING);
        var from = origins.itemOrigins(arriving.stream().map(org.ntrloc.graph.db.partition.register.WithheldItems.Withheld::itemId).toList());
        Map<String, Arriving> bySource = new java.util.HashMap<>();
        for (var item : arriving) { // oldest first
            var origin = from.get(item.itemId());
            if (origin == null) continue;
            bySource.merge(origin.source(), new Arriving(1, item.since()), (a, b) -> new Arriving(a.items() + b.items(), a.since()));
        }
        return all.stream().map(i -> inboundView(i, bySource.get(i.id().toString()), pointers.get(i.id()))).toList();
    }

    /** Takes peering down here, telling every peer until when and why; or changes what they're told. */
    @PostMapping("/maintenance")
    PeeringMaintenance.Notice beginMaintenance(@RequestBody Maintenance request, Authentication authentication) {
        NtrlocPrincipal admin = admin(authentication);
        if (request.until() != null && !request.until().isAfter(java.time.Instant.now())) {
            throw new PeeringException(400, "The time it's back has to be in the future");
        }
        maintenance.begin(request.until(), request.note(), admin.id());
        return maintenance.current().orElseThrow();
    }

    /** Brings peering back: peers' next tries get through, and what they held arrives. */
    @org.springframework.web.bind.annotation.DeleteMapping("/maintenance")
    ResponseEntity<Void> endMaintenance(Authentication authentication) {
        admin(authentication);
        maintenance.end();
        return ResponseEntity.noContent().build();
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
        // A peer nothing could be sent to is tried at once too, rather than at its next scheduled try.
        if (peers.of(relationshipId).isPresent()) {
            peers.probeNow(relationshipId);
            dispatcher.nudge();
        }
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
        return inboundViews(List.of(i), pointers()).getFirst();
    }

    private InboundView inboundView(Inbound i, @Nullable Arriving arriving, @Nullable ProblemsPointer pointer) {
        return InboundView.of(i, i.status() == PeeringRelationshipStore.InboundStatus.ACCEPTED ? inbound.lendsInForce(i) : i.lends(),
                store.changesHere(i.id(), 20), arriving, pointer);
    }

    private OutboundView outboundView(Outbound o) {
        return outboundView(o, pointers());
    }

    private OutboundView outboundView(Outbound o, Map<UUID, ProblemsPointer> pointers) {
        return OutboundView.of(o, lending.lendsOf(o.relationshipId()), peers.of(o.relationshipId()).map(PeerView::of).orElse(null),
                o.status() == PeeringRelationshipStore.OutboundStatus.ACCEPTED ? outbox.waiting(o.relationshipId()) : 0,
                pointers.get(o.relationshipId()));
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
