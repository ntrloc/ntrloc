/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.peering;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.OutboundHandshake;
import org.ntrloc.graph.peering.exchange.outbound.OutboundStateStore;
import org.ntrloc.graph.peering.exchange.outbound.PeeringDispatcher;
import org.ntrloc.graph.peering.exchange.PeeringException;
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
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Peering screen's API (admins only): this domain's name and URL for peers, its relationships in both directions,
 * asking for one, deciding on those asked of it, and revoking (which removes everything received over it; see what
 * first). Private keys never leave the store through here.
 */
@RestController
@RequestMapping("/api/admin/peering")
public class PeeringAdminController {

    /**
     * domain, url: what this domain calls itself to peers and where they reach it; null until set. removable: whether
     * they may be removed (no relationship is open). lendable: this domain's own types, to choose what a new
     * relationship lends. broughtByCopies: what lending a type as copies brings with it (its supertypes, then traits),
     * for types that bring something.
     */
    record Overview(@Nullable String domain, @Nullable String url, boolean removable, List<String> lendable, Map<String, PeeringLendingService.Brought> broughtByCopies,
                    List<PeeringAdminViews.OutboundView> outbound, List<PeeringAdminViews.InboundView> inbound, @Nullable PeeringMaintenanceStore.Notice maintenance) {
    }

    /** Taking peering down here for maintenance: until when, if known, and why, both told to peers. */
    record Maintenance(@Nullable Instant until, @Nullable String note) {
    }

    record Self(String name, String url) {
    }

    record Move(String url) {
    }

    /**  lookups: whether the target may look up what's sent; offered unless asked not to. */
    record NewRelationship(String url, @Nullable Boolean lookups, @Nullable List<Delivery.Lend> lends) {
    }

    private final PeeringLendingService lendingService;
    private final PeeringSelfService self;
    private final OutboundHandshake outbound;
    private final ExternalPrincipalResolver principalResolver;
    private final OutboundStateStore peers;
    private final PeeringMaintenanceStore maintenance;
    private final PeeringDispatcher dispatcher;
    private final PeeringAdminViews views;
    private final PeeringRelationshipService relationships;

    /**
     * Creates the controller.
     *
     * @param self this domain's name and URL
     * @param outbound asks for and checks relationships
     * @param principalResolver who is asking
     * @param peers peers that cannot be sent to
     * @param maintenance this domain's maintenance notice
     * @param dispatcher sends to peers
     * @param views builds the screen's views
     * @param relationships the relationships
     * @param lendingService what may be lent
     */
    public PeeringAdminController(PeeringSelfService self, OutboundHandshake outbound,
                           ExternalPrincipalResolver principalResolver, OutboundStateStore peers,
                           PeeringMaintenanceStore maintenance, PeeringDispatcher dispatcher, PeeringAdminViews views, PeeringRelationshipService relationships, PeeringLendingService lendingService) {
        this.lendingService = lendingService;
        this.relationships = relationships;
        this.self = self;
        this.outbound = outbound;
        this.principalResolver = principalResolver;
        this.peers = peers;
        this.maintenance = maintenance;
        this.dispatcher = dispatcher;
        this.views = views;
    }

    @GetMapping
    Overview overview(Authentication authentication) {
        admin(authentication);
        var all = views.all();
        var us = self.current();
        return new Overview(us.map(PeeringSelfRecord::name).orElse(null), us.map(PeeringSelfRecord::url).orElse(null), !self.anyOpen(),
                lendingService.lendable(), lendingService.broughtByCopies(), all.outbound(), all.inbound(),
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

    /** Sets or changes what this domain calls itself to peers and where they reach it; peers are told of a change. */
    @org.springframework.web.bind.annotation.PutMapping("/self")
    PeeringSelfRecord setSelf(@RequestBody Self request, Authentication authentication) {
        return self.set(request.name(), request.url(), admin(authentication).id());
    }

    /** Removes them: only while no relationship is open. */
    @org.springframework.web.bind.annotation.DeleteMapping("/self")
    ResponseEntity<Void> removeSelf(Authentication authentication) {
        admin(authentication);
        self.remove();
        return ResponseEntity.noContent().build();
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

    /**  Proposes new grants for an accepted relationship; the target's admin decides. */
    @PostMapping("/outbound/{relationshipId}/change")
    PeeringAdminViews.OutboundView propose(@PathVariable UUID relationshipId, @RequestBody Change change, Authentication authentication) {
        NtrlocPrincipal admin = admin(authentication);
        return views.outbound(outbound.propose(relationshipId, change.lends() == null ? List.of() : change.lends(), admin.id()));
    }

    /** Where a target is reached, for one that moved before this domain heard it say so. */
    @org.springframework.web.bind.annotation.PutMapping("/outbound/{relationshipId}/url")
    PeeringAdminViews.OutboundView move(@PathVariable UUID relationshipId, @RequestBody Move request, Authentication authentication) {
        admin(authentication);
        relationships.moveTarget(relationshipId, OutboundHandshake.normalize(request.url()));
        dispatcher.nudge();
        return views.outbound(outbound.check(relationshipId));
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
