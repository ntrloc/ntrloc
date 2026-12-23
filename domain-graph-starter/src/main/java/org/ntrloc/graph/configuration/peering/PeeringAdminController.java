package org.ntrloc.graph.configuration.peering;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.InboundHandshake;
import org.ntrloc.graph.peering.exchange.OutboundHandshake;
import org.ntrloc.graph.peering.exchange.outbound.OutboundStateStore;
import org.ntrloc.graph.peering.exchange.outbound.PeeringDispatcher;
import org.ntrloc.graph.peering.exchange.PeeringException;
import org.ntrloc.graph.peering.exchange.PeeringProperties;
import org.ntrloc.graph.peering.exchange.outbound.PeeringTypeLending;
import org.ntrloc.graph.peering.exchange.inbound.ProxyReceiver;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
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
public class PeeringAdminController {

    /** lendable: this domain's own types, to choose what a new relationship lends (§11.12). */
    // broughtByCopies: what lending a type as copies brings with it (its supertypes, then traits), for types that bring something.
    record Overview(String domain, @Nullable String url, List<String> lendable, Map<String, PeeringLendingService.Brought> broughtByCopies,
                    List<PeeringAdminViews.OutboundView> outbound, List<PeeringAdminViews.InboundView> inbound, @Nullable PeeringMaintenanceStore.Notice maintenance) {
    }

    /** Taking peering down here for maintenance: until when, if known, and why, both told to peers. */
    record Maintenance(@Nullable Instant until, @Nullable String note) {
    }

    /** lookups: whether the target may look up what's sent (§11.9); offered unless asked not to. */
    record NewRelationship(String url, @Nullable Boolean lookups, @Nullable List<Delivery.Lend> lends) {
    }

    private final PeeringLendingService lendingService;
    private final PeeringProperties properties;
    private final OutboundHandshake outbound;
    private final InboundHandshake inbound;
    private final ExternalPrincipalResolver principalResolver;
    private final PeeringTypeLending lending;
    private final OutboundStateStore peers;
    private final PeeringMaintenanceStore maintenance;
    private final PeeringDispatcher dispatcher;
    private final PeeringAdminViews views;
    private final PeeringRelationshipService relationships;

    public PeeringAdminController(PeeringProperties properties, OutboundHandshake outbound, InboundHandshake inbound,
                           ExternalPrincipalResolver principalResolver, PeeringTypeLending lending, OutboundStateStore peers,
                           PeeringMaintenanceStore maintenance, PeeringDispatcher dispatcher, PeeringAdminViews views, PeeringRelationshipService relationships, PeeringLendingService lendingService) {
        this.lendingService = lendingService;
        this.relationships = relationships;
        this.properties = properties;
        this.outbound = outbound;
        this.inbound = inbound;
        this.principalResolver = principalResolver;
        this.lending = lending;
        this.peers = peers;
        this.maintenance = maintenance;
        this.dispatcher = dispatcher;
        this.views = views;
    }

    @GetMapping
    Overview overview(Authentication authentication) {
        admin(authentication);
        var all = views.all();
        return new Overview(properties.domain(), properties.url(), lendingService.lendable(), lendingService.broughtByCopies(), all.outbound(), all.inbound(),
                maintenance.current().orElse(null));
    }

    /** Takes peering down here, telling every peer until when and why; or changes what they're told. */
    @PostMapping("/maintenance")
    PeeringMaintenanceStore.Notice beginMaintenance(@RequestBody Maintenance request, Authentication authentication) {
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
    ResponseEntity<PeeringAdminViews.OutboundView> request(@RequestBody NewRelationship request, Authentication authentication) {
        NtrlocPrincipal admin = admin(authentication);
        return ResponseEntity.status(201).body(views.outbound(outbound.request(request.url(), !Boolean.FALSE.equals(request.lookups()),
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
    PeeringAdminViews.OutboundView propose(@PathVariable UUID relationshipId, @RequestBody Change change, Authentication authentication) {
        NtrlocPrincipal admin = admin(authentication);
        return views.outbound(outbound.propose(relationshipId, change.lends() == null ? List.of() : change.lends(), admin.id()));
    }

    @PostMapping("/outbound/{relationshipId}/check")
    PeeringAdminViews.OutboundView check(@PathVariable UUID relationshipId, Authentication authentication) {
        admin(authentication);
        // A peer nothing could be sent to is tried at once too, rather than at its next scheduled try.
        if (peers.of(relationshipId).isPresent()) {
            peers.probeNow(relationshipId);
            dispatcher.nudge();
        }
        return views.outbound(outbound.check(relationshipId));
    }

    @PostMapping("/inbound/{relationshipId}/accept")
    PeeringAdminViews.InboundView accept(@PathVariable UUID relationshipId, Authentication authentication) {
        return views.inbound(relationships.accept(relationshipId, admin(authentication).id()));
    }

    @PostMapping("/inbound/{relationshipId}/reject")
    PeeringAdminViews.InboundView reject(@PathVariable UUID relationshipId, Authentication authentication) {
        return views.inbound(relationships.reject(relationshipId, admin(authentication).id()));
    }

    @PostMapping("/inbound/{relationshipId}/change/accept")
    PeeringAdminViews.InboundView acceptChange(@PathVariable UUID relationshipId, Authentication authentication) {
        return views.inbound(relationships.decideChange(relationshipId, true, admin(authentication).id()));
    }

    @PostMapping("/inbound/{relationshipId}/change/decline")
    PeeringAdminViews.InboundView declineChange(@PathVariable UUID relationshipId, Authentication authentication) {
        return views.inbound(relationships.decideChange(relationshipId, false, admin(authentication).id()));
    }

    /** What revoking would remove, for the confirmation an admin is asked. */
    @GetMapping("/inbound/{relationshipId}/revocation")
    ProxyReceiver.Release revocation(@PathVariable UUID relationshipId, Authentication authentication) {
        admin(authentication);
        return relationships.revocationPreview(relationshipId);
    }

    record RevokedView(PeeringAdminViews.InboundView relationship, ProxyReceiver.Release released) {
    }

    @PostMapping("/inbound/{relationshipId}/revoke")
    RevokedView revoke(@PathVariable UUID relationshipId, Authentication authentication) {
        var revoked = relationships.revoke(relationshipId, admin(authentication));
        return new RevokedView(views.inbound(revoked.relationship()), revoked.released());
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
