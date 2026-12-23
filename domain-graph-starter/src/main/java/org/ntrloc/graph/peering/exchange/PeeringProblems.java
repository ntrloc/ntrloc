/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import org.ntrloc.graph.peering.exchange.inbound.InboundRefusalService;
import org.ntrloc.graph.peering.exchange.inbound.InboundRefusalStore;
import org.ntrloc.graph.peering.exchange.outbound.OutboundStateStore;
import org.ntrloc.graph.peering.exchange.outbound.PeerFailure;
import org.ntrloc.graph.peering.exchange.outbound.PeeringContentOutboxStore;
import org.ntrloc.graph.peering.exchange.outbound.PeeringDispatcher;
import org.ntrloc.graph.peering.exchange.outbound.PeeringOutboxStore;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.inventory.item.projection.ItemProjectionEngine;
import org.ntrloc.graph.runtime.problem.OperationalProblem;
import org.ntrloc.graph.runtime.problem.OperationalProblems;
import org.ntrloc.graph.runtime.problem.ProblemAction;
import org.ntrloc.graph.runtime.problem.ProblemView;
import org.springframework.lang.Nullable;

/**
 * Peering's problems, on the Operations screen (docs/ntrloc-operational-problems-design.md §3, core repo), computed
 * from what's stored, never stored themselves.
 *
 * <p>As a source: the peer level (§3.3): a peer that can't be reached (once it's lasted long enough to be more than a
 * blip), one down for maintenance (a notice, at once), one that doesn't recognise this domain; each pre-empts
 * everything else to that peer. The type level (§3.4): a type the target refused, held with whatever depends on it. The
 * item level (§3.5): items of a type refused for one reason, grouped; pre-empted by their type being held. Each is a
 * problem at once when the refusal is definite, or when an unexpected failure persists: refused
 * {@value #PERSISTS_AFTER_ATTEMPTS} times over at least {@code ntrloc.peering.failing-after}.
 *
 * <p>As a target: what it refused definitely from a source, by type and by items of a type; no actions, as it can't
 * resend, but its admin may be the one to fix the cause.
 */
public class PeeringProblems implements OperationalProblems<PeeringProblems.PeeringProblem> {

    static final String AREA = "peering";
    private static final ProblemView.ProblemLink PEERING = new ProblemView.ProblemLink("Peering", "/peering");

    /** The peer a problem is about: the relationship over which nothing can be sent, and whom it's with. */
    public record Peer(UUID relationshipId, String name, String url) {
    }

    public static final int PERSISTS_AFTER_ATTEMPTS = 5;

    public sealed interface PeeringProblem extends OperationalProblem
            permits PeerUnreachable, PeerInMaintenance, PeerNotRecognised, TypeHeld, ItemsFailing, TypesRefusedFrom, ItemsRefusedFrom {
        /** The other domain: the peer sent to, or, for what's refused here, the source. */
        Peer peer();
    }

    /** A type, by its id where it's defined, with the name to show. */
    record TypeRef(UUID id, String name) {
    }

    /** An item, with the label to show. */
    record ItemRef(UUID id, String label) {
    }

    /** Why: the target's reason and its words. */
    record Refusal(Delivery.Reason reason, String text) {
    }

    enum TypeChange { LENT, REDEFINED, WITHDRAWN }

    private static final ProblemAction TRY_AGAIN = new ProblemAction("try-again", "Try again",
            "Sends it again, as it is now: once the cause is fixed, it goes; if not, it's held again with why.");

    // What the reason means, and who can act: the target's admin, this domain's, or either (§3.4).
    static String guidance(Delivery.Reason reason, String peer, @Nullable String typeName, String text) {
        return switch (reason) {
            case UNKNOWN_MESSAGE -> peer + " runs a version of ntrloc that can't receive this kind of change: its admin needs to upgrade it.";
            case CANT_HOLD_COPIES -> peer + " can no longer hold copies: its admin can reinstall copies there, or you can lend "
                    + (typeName == null ? "it" : typeName) + " as placeholders instead.";
            case NAME_TAKEN -> peer + " already has its own type named " + (typeName == null ? "that" : typeName)
                    + ": its admin needs to rename theirs, then try again here.";
            case CONTENT_MISMATCH -> "What arrived at " + peer + " didn't match what was sent: " + text;
            case NOT_VALID -> peer + " can't take this change: " + text;
            case FAILED, WAITING -> peer + " keeps failing to apply this change, which is likely a bug there for its admin to report: " + text;
        };
    }

    record TypeHeld(Peer peer, TypeRef type, TypeChange change, Refusal refusal, Instant since, long waiting) implements PeeringProblem {
        @Override
        public String key() {
            return OperationalProblem.key(AREA, kind(), peer.relationshipId(), type.id());
        }

        @Override
        public String kind() {
            return "type-held";
        }

        @Override
        public List<ProblemAction> actions() {
            return List.of(TRY_AGAIN);
        }

        @Override
        public ProblemView view() {
            return new ProblemView(type.name() + " can't be sent to " + peer.name(),
                    guidance(refusal.reason(), peer.name(), type.name(), refusal.text()) + " Until then, " + type.name()
                            + " and what depends on it are held. " + waitingText(waiting), PEERING);
        }
    }

    record ItemsFailing(Peer peer, TypeRef type, Refusal refusal, Instant since, int items, List<ItemRef> first) implements PeeringProblem {
        @Override
        public String key() {
            return OperationalProblem.key(AREA, kind(), peer.relationshipId(), type.id(), refusal.reason());
        }

        @Override
        public String kind() {
            return "items-failing";
        }

        @Override
        public List<ProblemAction> actions() {
            return List.of(TRY_AGAIN);
        }

        @Override
        public ProblemView view() {
            String what = items == 1 && first.size() == 1 ? first.getFirst().label() : items + " changes to " + type.name();
            return new ProblemView(what + " can't be sent to " + peer.name(),
                    guidance(refusal.reason(), peer.name(), type.name(), refusal.text()), PEERING);
        }
    }

    record TypesRefusedFrom(Peer peer, TypeRef type, Refusal refusal, Instant since) implements PeeringProblem {
        @Override
        public String key() {
            return OperationalProblem.key(AREA, kind(), peer.relationshipId(), type.id());
        }

        @Override
        public String kind() {
            return "type-refused";
        }

        @Override
        public ProblemView view() {
            return new ProblemView("Refusing " + type.name() + " from " + peer.name(), refusal.text() + ". " + peer.name()
                    + " holds it, and what depends on it, until the cause is fixed and it's tried again there.", PEERING);
        }
    }

    record ItemsRefusedFrom(Peer peer, TypeRef type, Refusal refusal, Instant since, int items) implements PeeringProblem {
        @Override
        public String key() {
            return OperationalProblem.key(AREA, kind(), peer.relationshipId(), type.id(), refusal.reason());
        }

        @Override
        public String kind() {
            return "items-refused";
        }

        @Override
        public ProblemView view() {
            return new ProblemView("Refusing " + (items == 1 ? "a change" : items + " changes") + " to " + type.name() + " from " + peer.name(),
                    refusal.text(), PEERING);
        }
    }

    private static final ProblemAction TRY_NOW = new ProblemAction("try-now", "Try now", "Tries reaching it at once, rather than at the next scheduled try.");

    record PeerUnreachable(Peer peer, PeerFailure.Observed observed, String detail, Instant since, long waiting) implements PeeringProblem {
        @Override
        public String key() {
            return OperationalProblem.key(AREA, kind(), peer.relationshipId());
        }

        @Override
        public String kind() {
            return "peer-unreachable";
        }

        @Override
        public List<ProblemAction> actions() {
            return List.of(TRY_NOW);
        }

        @Override
        public ProblemView view() {
            return new ProblemView("Can't reach " + peer.name(), usually(observed) + " " + waitingText(waiting) + " (" + detail + ")", PEERING);
        }

        private static String usually(PeerFailure.Observed observed) {
            return switch (observed) {
                case NAME_NOT_FOUND -> "Its address can't be found: its hostname may have changed, or DNS is broken.";
                case CONNECTION_REFUSED -> "Nothing is answering at its address: it's probably down.";
                case TIMED_OUT -> "It doesn't answer in time: a network problem or a firewall, probably.";
                case GATEWAY_ERROR -> "Something in front of it answers, but it doesn't: it's probably down.";
                case CERTIFICATE -> "Its certificate isn't accepted: TLS is misconfigured on one side.";
                case OTHER -> "It doesn't answer as it should.";
            };
        }
    }

    record PeerInMaintenance(Peer peer, @Nullable Instant until, @Nullable String note, Instant since, long waiting) implements PeeringProblem {
        @Override
        public String key() {
            return OperationalProblem.key(AREA, kind(), peer.relationshipId());
        }

        @Override
        public String kind() {
            return "peer-in-maintenance";
        }

        @Override
        public Severity severity() {
            return Severity.NOTICE;
        }

        @Override
        public List<ProblemAction> actions() {
            return List.of(TRY_NOW);
        }

        @Override
        public ProblemView view() {
            String said = note == null ? "" : "Its admin says: “" + note + "”. ";
            return new ProblemView(peer.name() + " is down for maintenance", said + waitingText(waiting) + " They go once it's back.", PEERING);
        }
    }

    record PeerNotRecognised(Peer peer, String detail, Instant since, long waiting) implements PeeringProblem {
        @Override
        public String key() {
            return OperationalProblem.key(AREA, kind(), peer.relationshipId());
        }

        @Override
        public String kind() {
            return "peer-not-recognised";
        }

        @Override
        public ProblemView view() {
            return new ProblemView(peer.name() + " doesn't recognise this domain",
                    "It answers, but not to this domain's relationship: the relationship may have been reset, or its keys changed, on "
                            + peer.name() + "'s side. Its admin and this domain's need to sort it out; asking for a new relationship may be needed. "
                            + waitingText(waiting), PEERING);
        }
    }

    private static String waitingText(long waiting) {
        if (waiting == 0) return "No changes are waiting.";
        return waiting == 1 ? "1 change is waiting to go." : waiting + " changes are waiting to go.";
    }

    private final OutboundStateStore peers;
    private final PeeringRelationshipService relationships;
    private final PeeringOutboxStore outbox;
    private final PeeringContentOutboxStore content;
    private final PeeringProperties properties;
    private final PeeringDispatcher dispatcher;
    private final InboundRefusalService inboundRefusals;
    private final Naming naming;
    private final Clock clock = Clock.systemUTC();

    // Many collaborators by nature (java:S107): problems are read from every source of trouble: peers, both outboxes, refusals and relationships.
    @SuppressWarnings("java:S107")
    PeeringProblems(OutboundStateStore peers, PeeringRelationshipService relationships, PeeringOutboxStore outbox, PeeringContentOutboxStore content, PeeringProperties properties,
                    PeeringDispatcher dispatcher, InboundRefusalService inboundRefusals, Naming naming) {
        this.inboundRefusals = inboundRefusals;
        this.naming = naming;
        this.peers = peers;
        this.relationships = relationships;
        this.outbox = outbox;
        this.content = content;
        this.properties = properties;
        this.dispatcher = dispatcher;
    }

    @Override
    public String area() {
        return AREA;
    }

    @Override
    public String label() {
        return "Peering";
    }

    @Override
    public List<PeeringProblem> current() {
        Instant now = clock.instant();
        List<PeeringProblem> problems = new ArrayList<>();
        Set<UUID> blocked = new java.util.HashSet<>();
        for (var state : peers.all()) {
            var relationship = relationships.outbound(state.relationshipId()).filter(r -> r.status() == PeeringRelationshipStore.OutboundStatus.ACCEPTED);
            if (relationship.isEmpty()) continue;
            blocked.add(state.relationshipId()); // pre-empts its type and item problems, shown or not yet
            var peer = new Peer(state.relationshipId(), relationship.get().targetName(), relationship.get().targetUrl());
            long waiting = outbox.waiting(state.relationshipId());
            switch (state.state()) {
                case UNREACHABLE -> {
                    if (!state.since().plus(properties.unreachableAfter()).isAfter(now)) {
                        problems.add(new PeerUnreachable(peer, state.observed() == null ? PeerFailure.Observed.OTHER : state.observed(),
                                String.valueOf(state.detail()), state.since(), waiting));
                    }
                }
                case MAINTENANCE -> problems.add(new PeerInMaintenance(peer, state.maintenanceUntil(), state.maintenanceNote(), state.since(), waiting));
                case NOT_RECOGNISED -> problems.add(new PeerNotRecognised(peer, String.valueOf(state.detail()), state.since(), waiting));
            }
        }
        Names names = new Names();
        held(now, blocked, names, problems);
        refusedHere(problems);
        return problems;
    }

    // Whether a refusal is a problem now: definite, or an unexpected failure that has persisted.
    private boolean persists(PeeringOutboxStore.Refused r, Instant now) {
        return r.reason().definite()
                || (r.refusals() >= PERSISTS_AFTER_ATTEMPTS && !r.failingSince().plus(properties.failingAfter()).isAfter(now));
    }

    private void held(Instant now, Set<UUID> blocked, Names names, List<PeeringProblem> problems) {
        Map<UUID, List<PeeringOutboxStore.Refused>> byRelationship = new LinkedHashMap<>();
        for (var r : allRefused()) {
            if (!blocked.contains(r.relationshipId()) && persists(r, now)) byRelationship.computeIfAbsent(r.relationshipId(), _ -> new ArrayList<>()).add(r);
        }
        byRelationship.forEach((relationshipId, refused) -> {
            var relationship = relationships.outbound(relationshipId).filter(o -> o.status() == PeeringRelationshipStore.OutboundStatus.ACCEPTED);
            if (relationship.isEmpty()) return;
            var peer = new Peer(relationshipId, relationship.get().targetName(), relationship.get().targetUrl());
            Map<UUID, Long> waiting = outbox.waitingByType(relationshipId);
            // Types held: the first refusal of each, which the rest wait behind.
            Map<UUID, PeeringOutboxStore.Refused> typesHeld = new LinkedHashMap<>();
            refused.stream().filter(r -> InboundRefusalService.typeLevel(r.kind())).forEach(r -> typesHeld.putIfAbsent(r.originTypeId(), r));
            typesHeld.values().forEach(r -> problems.add(new TypeHeld(peer, names.type(r.originTypeId()), change(r.kind()),
                    new Refusal(r.reason(), r.text()), r.failingSince(), waiting.getOrDefault(r.originTypeId(), 0L))));
            // Items failing: by type and reason, under types not held.
            Map<List<Object>, List<PeeringOutboxStore.Refused>> groups = new LinkedHashMap<>();
            refused.stream().filter(r -> !InboundRefusalService.typeLevel(r.kind()) && !typesHeld.containsKey(r.originTypeId()))
                    .forEach(r -> groups.computeIfAbsent(List.of(r.originTypeId(), r.reason()), _ -> new ArrayList<>()).add(r));
            groups.values().forEach(group -> problems.add(itemsFailing(peer, names, group)));
        });
    }

    // One type's items refused for one reason: how many things, and up to five of the items.
    private ItemsFailing itemsFailing(Peer peer, Names names, List<PeeringOutboxStore.Refused> group) {
        var first = group.getFirst();
        Set<UUID> things = new LinkedHashSet<>();
        Set<UUID> items = new LinkedHashSet<>();
        group.forEach(r -> {
            things.add(r.originItemId() == null ? r.id() : r.originItemId());
            UUID item = itemOf(r);
            if (item != null && items.size() < 5) items.add(item);
        });
        return new ItemsFailing(peer, names.type(first.originTypeId()), new Refusal(first.reason(), first.text()),
                group.stream().map(PeeringOutboxStore.Refused::failingSince).min(Instant::compareTo).orElse(first.failingSince()), things.size(),
                items.stream().map(this::itemRef).filter(Objects::nonNull).toList());
    }

    private void refusedHere(List<PeeringProblem> problems) {
        Map<List<Object>, List<InboundRefusalStore.Refusal>> groups = new LinkedHashMap<>();
        for (var r : inboundRefusals.all()) {
            groups.computeIfAbsent(r.level() == InboundRefusalStore.Level.TYPE ? List.of(r.relationshipId(), r.about())
                    : List.of(r.relationshipId(), r.originTypeId(), r.reason()), _ -> new ArrayList<>()).add(r);
        }
        groups.values().forEach(group -> {
            var first = group.getFirst();
            var source = relationships.inbound(first.relationshipId());
            if (source.isEmpty()) return;
            var peer = new Peer(first.relationshipId(), source.get().requesterName(), String.valueOf(source.get().sourceUrl()));
            var type = new TypeRef(first.originTypeId(), first.typeName() == null ? "a type" : first.typeName());
            var refusal = new Refusal(first.reason(), first.text());
            if (first.level() == InboundRefusalStore.Level.TYPE) problems.add(new TypesRefusedFrom(peer, type, refusal, first.since()));
            else problems.add(new ItemsRefusedFrom(peer, type, refusal, first.since(), group.size()));
        });
    }

    private static TypeChange change(Delivery.Kind kind) {
        return switch (kind) {
            case TYPE_REDEFINED -> TypeChange.REDEFINED;
            case TYPE_WITHDRAWN -> TypeChange.WITHDRAWN;
            default -> TypeChange.LENT;
        };
    }

    // The item a refused message is about, where it says: its own, a link's first end, a binary's item.
    private @Nullable UUID itemOf(PeeringOutboxStore.Refused r) {
        return switch (r.kind()) {
            case ITEM_CREATED, ITEM_COPIED, ITEM_UPDATED, ITEM_RECLAIMED, ITEM_SETTLED -> r.originItemId();
            case LINK_MADE -> payloadId(r, "itemA");
            case BINARY_LINKED -> payloadId(r, "itemId");
            default -> null;
        };
    }

    private static @Nullable UUID payloadId(PeeringOutboxStore.Refused r, String field) {
        if (r.payload() == null) return null;
        var matcher = java.util.regex.Pattern.compile("\"" + field + "\"\\s*:\\s*\"([0-9a-f-]{36})\"").matcher(r.payload());
        return matcher.find() ? UUID.fromString(matcher.group(1)) : null;
    }

    private @Nullable ItemRef itemRef(UUID itemId) {
        return naming.register().findItemTypeId(itemId).flatMap(type -> naming.projections().projectOne(type, itemId))
                .map(item -> new ItemRef(itemId, item.displayLabel() == null || item.displayLabel().isBlank() ? "An item" : item.displayLabel()))
                .orElse(null);
    }

    // This domain's type names, by id: item types, and link types by their definition's id. Read once per working out.
    private final class Names {
        private Map<UUID, String> byId;

        TypeRef type(UUID id) {
            if (byId == null) {
                byId = new HashMap<>();
                for (var type : naming.schemaService().getAdminSchema().items()) {
                    byId.put(type.id(), type.name());
                    if (type.links() != null) type.links().forEach((name, views) -> views.forEach(v -> byId.putIfAbsent(v.linkId(), name)));
                }
            }
            return new TypeRef(id, byId.getOrDefault(id, "A type no longer here"));
        }
    }

    /** Where the names of types and items come from. */
    record Naming(SchemaService schemaService, RegisterStoreReader register, ItemProjectionEngine projections) {
    }

    @Override
    public void act(PeeringProblem problem, String actionId, NtrlocPrincipal by) {
        switch (problem) {
            case PeerUnreachable p -> tryNow(p.peer());
            case PeerInMaintenance p -> tryNow(p.peer());
            case TypeHeld p -> tryAgain(r -> r.relationshipId().equals(p.peer().relationshipId()) && InboundRefusalService.typeLevel(r.kind())
                    && r.originTypeId().equals(p.type().id()));
            case ItemsFailing p -> tryAgain(r -> r.relationshipId().equals(p.peer().relationshipId()) && !InboundRefusalService.typeLevel(r.kind())
                    && r.originTypeId().equals(p.type().id()) && r.reason() == p.refusal().reason());
            default -> {
                // no actions
            }
        }
    }

    // Refused changes, and files that can't be sent (§3.7), which are item-level as a change about the item is.
    private List<PeeringOutboxStore.Refused> allRefused() {
        List<PeeringOutboxStore.Refused> all = new ArrayList<>(outbox.refused());
        all.addAll(content.refused());
        return all;
    }

    private void tryNow(Peer peer) {
        peers.probeNow(peer.relationshipId());
        dispatcher.nudge();
    }

    private void tryAgain(java.util.function.Predicate<PeeringOutboxStore.Refused> which) {
        var ids = allRefused().stream().filter(which).map(PeeringOutboxStore.Refused::id).toList();
        outbox.retry(ids);
        content.retry(ids);
        dispatcher.problemsChangedNow();
        dispatcher.nudge();
    }
}
