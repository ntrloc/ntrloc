/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.peering;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.inbound.InboundStateStore;
import org.ntrloc.graph.peering.exchange.outbound.OutboundStateStore;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.peering.exchange.outbound.PeeringOutboxStore;
import org.ntrloc.graph.peering.exchange.PeeringProblems;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.ntrloc.graph.inventory.item.WithheldItems;
import org.springframework.lang.Nullable;

/**
 * The Peering screen's views of relationships: each with its grants, its peer's state, what's waiting or arriving, a
 * pointer to its problems, and whether its peer has heard this domain's name and URL as they are now (upToDate; null
 * for a finished relationship, or with none set).
 */
public class PeeringAdminViews {

    /**  A peer nothing can be sent to now: why, since when, and when it's next tried. */
    record PeerView(String state, Instant since, @Nullable String observed, @Nullable String detail, @Nullable Instant maintenanceUntil,
                    @Nullable String maintenanceNote, Instant nextTry) {
        static PeerView of(OutboundStateStore.PeerState s) {
            return new PeerView(s.state().name(), s.since(), s.observed() == null ? null : s.observed().name(), s.detail(), s.maintenanceUntil(),
                    s.maintenanceNote(), s.nextProbeAt());
        }
    }

    record OutboundView(UUID relationshipId, String targetName, String targetUrl, String fingerprint, String status, Instant requestedAt,
                        @Nullable String requestedBy, Instant statusChangedAt, @Nullable Instant lastCheckedAt, @Nullable String lastCheckError,
                        boolean lookupsOffered, @Nullable String targetFingerprint, List<Delivery.Lend> lends,
                        @Nullable PeeringRelationshipStore.Proposal proposal, @Nullable Boolean targetHoldsCopies,
                        @Nullable PeerView peer, long waiting, @Nullable ProblemsPointer problems, @Nullable Boolean upToDate) {
        static OutboundView of(OutboundRelationshipRecord o, OutboundStateStore.LastCheck check, List<Delivery.Lend> lends, @Nullable PeerView peer, long waiting,
                               @Nullable ProblemsPointer problems, Optional<PeeringSelfRecord> us) {
            Boolean upToDate = null;
            if (!o.status().finished()) {
                // The target hears this domain's URL only if it may look up what's sent.
                upToDate = us.map(u -> u.name().equals(o.toldName())
                        && Objects.equals(o.lookupsOffered() ? u.url() : null, o.toldUrl())).orElse(null);
            }
            return new OutboundView(o.relationshipId(), o.targetName(), o.targetUrl(), o.fingerprint(), o.status().name(), o.requestedAt(),
                    o.requestedByName(), o.statusChangedAt(), check.at(), check.error(), o.lookupsOffered(), o.targetFingerprint(),
                    lends, o.proposal(), o.targetHoldsCopies(), peer, waiting, problems, upToDate);
        }
    }

    record InboundView(UUID relationshipId, String requesterName, String fingerprint, String status, Instant requestedAt,
                       @Nullable Instant decidedAt, @Nullable String decidedBy, long lastAppliedSequence, @Nullable Instant lastReceivedAt,
                       boolean lookupsOffered, @Nullable String sourceUrl, @Nullable String targetFingerprint,
                       @Nullable List<Delivery.Lend> lends, @Nullable PeeringRelationshipStore.Proposal proposal,
                       List<PeeringRelationshipStore.ChangeHere> changesHere, @Nullable Arriving arriving,
                       @Nullable ProblemsPointer problems, @Nullable Boolean upToDate) {
        static InboundView of(InboundRelationshipRecord i, InboundStateStore.InboundState state, @Nullable List<Delivery.Lend> lends,
                              List<PeeringRelationshipStore.ChangeHere> changesHere, @Nullable Arriving arriving, @Nullable ProblemsPointer problems,
                              @Nullable Boolean upToDate) {
            return new InboundView(i.id(), i.requesterName(), i.fingerprint(), i.status().name(), i.requestedAt(), i.decidedAt(),
                    i.decidedByName(), state.lastAppliedSequence(), state.lastReceivedAt(), i.lookupsOffered(), i.sourceUrl(), i.targetFingerprint(),
                    lends, i.proposal(), changesHere, arriving, problems, upToDate);
        }
    }

    /**
     * The Peering screen's pointer to the Problems card: a relationship's problems there, by how much they ask (alerts:
     * something wrong; notices: something to know), and the first alert's headline. The screen says so and points to
     * them; it doesn't repeat them.
     */
    record ProblemsPointer(int alerts, int notices, @Nullable String headline) {
    }

    /**
     * Copies arriving from the source, not shown to users until all of each has: how many, and since when the oldest
     * has been waiting.
     */
    record Arriving(int items, Instant since) {
    }

    record All(List<OutboundView> outbound, List<InboundView> inbound) {
    }

    private final PeeringLendingService lendingService;
    private final PeeringRelationshipService store;
    private final OutboundStateStore peers;
    private final InboundStateStore states;
    private final PeeringOutboxStore outbox;
    private final PeeringOrigins origins;
    private final PeeringProblems problems;
    private final WithheldItems withheld;
    private final PeeringSelfService self;

    /**
     * Creates the views.
     *
     * @param store the relationships
     * @param peers peers that cannot be sent to
     * @param outbox what is waiting to go
     * @param origins what is held from where
     * @param problems peering problems
     * @param withheld copies withheld until they settle
     * @param states how far deliveries have been applied
     * @param lendingService what is lent
     * @param self this domain's name and URL
     */
    // Many collaborators by nature (java:S107): the admin screen shows each relationship with its state, waiting
    // changes, arriving copies and problems.
    @SuppressWarnings("java:S107")
    public PeeringAdminViews(PeeringRelationshipService store, OutboundStateStore peers,
                      PeeringOutboxStore outbox, PeeringOrigins origins, PeeringProblems problems, WithheldItems withheld, InboundStateStore states, PeeringLendingService lendingService,
                      PeeringSelfService self) {
        this.self = self;
        this.lendingService = lendingService;
        this.states = states;
        this.store = store;
        this.peers = peers;
        this.outbox = outbox;
        this.origins = origins;
        this.problems = problems;
        this.withheld = withheld;
    }

    All all() {
        var pointers = pointers();
        var us = self.current();
        return new All(store.outbound().stream().map(o -> outboundView(o, pointers, us)).toList(), inboundViews(store.inbound(), pointers, us));
    }

    /** Each relationship's problems, by how much they ask; the first alert's headline. */
    private Map<UUID, ProblemsPointer> pointers() {
        Map<UUID, ProblemsPointer> byRelationship = new java.util.HashMap<>();
        for (var problem : problems.current()) {
            boolean alert = problem.severity() == org.ntrloc.graph.runtime.problem.OperationalProblem.Severity.ALERT;
            byRelationship.merge(problem.peer().relationshipId(),
                    new ProblemsPointer(alert ? 1 : 0, alert ? 0 : 1, alert ? problem.view().summary() : null),
                    (a, b) -> new ProblemsPointer(a.alerts() + b.alerts(), a.notices() + b.notices(), a.headline() != null ? a.headline() : b.headline()));
        }
        return byRelationship;
    }

    /** Each relationship's copies arriving, read once for all. */
    private List<InboundView> inboundViews(List<InboundRelationshipRecord> all, Map<UUID, ProblemsPointer> pointers, Optional<PeeringSelfRecord> us) {
        var arriving = withheld.all(WithheldItems.ARRIVING);
        var from = origins.itemOrigins(arriving.stream().map(WithheldItems.Withheld::itemId).toList());
        Map<String, Arriving> bySource = new java.util.HashMap<>();
        for (var item : arriving) { // oldest first
            var origin = from.get(item.itemId());
            if (origin == null) continue;
            bySource.merge(origin.source(), new Arriving(1, item.since()), (a, b) -> new Arriving(a.items() + b.items(), a.since()));
        }
        return all.stream().map(i -> inboundView(i, bySource.get(i.id().toString()), pointers.get(i.id()), us)).toList();
    }

    /** An accepted relationship's grants as in force here; a pending one's as asked for. */
    InboundView inbound(InboundRelationshipRecord i) {
        return inboundViews(List.of(i), pointers(), self.current()).getFirst();
    }

    private InboundView inboundView(InboundRelationshipRecord i, @Nullable Arriving arriving, @Nullable ProblemsPointer pointer,
                                    Optional<PeeringSelfRecord> us) {
        Boolean upToDate = i.status().finished() ? null : us.map(u -> u.name().equals(i.toldName()) && u.url().equals(i.toldUrl())).orElse(null);
        return InboundView.of(i, states.of(i.id()), i.status() == PeeringRelationshipStore.InboundStatus.ACCEPTED ? lendingService.lendsInForce(i) : i.lends(),
                store.changesHere(i.id(), 20), arriving, pointer, upToDate);
    }

    OutboundView outbound(OutboundRelationshipRecord o) {
        return outboundView(o, pointers(), self.current());
    }

    private OutboundView outboundView(OutboundRelationshipRecord o, Map<UUID, ProblemsPointer> pointers, Optional<PeeringSelfRecord> us) {
        return OutboundView.of(o, peers.lastCheck(o.relationshipId()), lendingService.lendsOf(o.relationshipId()), peers.of(o.relationshipId()).map(PeerView::of).orElse(null),
                o.status() == PeeringRelationshipStore.OutboundStatus.ACCEPTED ? outbox.waiting(o.relationshipId()) : 0,
                pointers.get(o.relationshipId()), us);
    }
}
