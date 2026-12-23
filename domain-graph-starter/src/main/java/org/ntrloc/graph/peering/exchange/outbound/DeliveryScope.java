/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * What a queued message is about, so a message the target hasn't applied holds up only what depends on it
 * (docs/ntrloc-operational-problems-design.md §3.6, core repo). A message touches things (its type, its item, a link,
 * a binary) and needs others there first (an item needs its type; a link, its link type). It waits for an earlier,
 * unapplied message that touches anything it touches or needs.
 *
 * <p>A link touches both its ends, not just needs them: so a held link holds up its ends' later messages too. Otherwise
 * an end's removal could overtake the link, which would then fail at the target for ever, its own removal stuck behind
 * it. That holds up a little more than strictly needed, only while something is held, and is never wrong.
 */
final class DeliveryScope {

    record Scope(Set<String> touches, Set<String> needs) {
        Set<String> all() {
            Set<String> all = new HashSet<>(touches);
            all.addAll(needs);
            return all;
        }
    }

    private static final String ITEM = "item:";
    private static final String BINARY = "binary:";

    private final ObjectMapper objectMapper;

    DeliveryScope(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    Scope of(PeeringOutboxStore.Pending p) {
        String type = "type:" + p.originTypeId();
        return switch (p.kind()) {
            case TYPE_LENT, TYPE_MATERIALIZED, TYPE_REACHABLE, TYPE_REDEFINED, TYPE_WITHDRAWN -> new Scope(Set.of(type), Set.of());
            case LINK_TYPE_LENT -> new Scope(Set.of("linkType:" + p.originTypeId()), Set.of());
            case ITEM_CREATED, ITEM_COPIED, ITEM_UPDATED, ITEM_RECLAIMED -> new Scope(Set.of(ITEM + p.originItemId()), Set.of(type));
            // After everything about its item and the group's files: so it goes only once they've all arrived (§3.7).
            case ITEM_SETTLED -> new Scope(settledTouches(p), Set.of(type));
            case LINK_MADE -> new Scope(Set.of("link:" + p.originItemId(), ITEM + field(p, "itemA"), ITEM + field(p, "itemB")),
                    Set.of("linkType:" + p.originTypeId()));
            case LINK_REMOVED -> new Scope(Set.of("link:" + p.originItemId()), Set.of());
            case BINARY_LINKED -> new Scope(Set.of("binaryLink:" + p.originItemId(), ITEM + field(p, "itemId"), BINARY + field(p, "binaryId")),
                    Set.of(type));
            case BINARY_UNLINKED -> new Scope(Set.of("binaryLink:" + p.originItemId()), Set.of());
            case BINARY_DESCRIBED -> new Scope(Set.of(BINARY + p.originItemId()), Set.of());
            case DERIVED_LINKED -> new Scope(Set.of("derivation:" + p.originItemId(), BINARY + field(p, "binaryA"), BINARY + field(p, "binaryB")),
                    Set.of(type));
            case DERIVED_UNLINKED -> new Scope(Set.of("derivation:" + p.originItemId()), Set.of());
            case UNKNOWN -> throw new IllegalStateException("never queued");
        };
    }

    /**
     * What can go now, in order, up to limit: every message that's due and doesn't wait for an earlier one still held
     * (not due, or itself waiting). Each comes with the earlier ones of the batch it depends on, by outbox id, so the
     * target doesn't apply it if it refuses one of those.
     */
    record Chosen(PeeringOutboxStore.Pending message, Set<UUID> after) {
    }

    List<Chosen> choose(List<PeeringOutboxStore.Pending> queued, java.time.Instant now, int limit) {
        return choose(queued, now, limit, Set.of());
    }

    /**
     * As above, with the binaries whose bytes haven't gone yet (§3.7): a message linking one waits for them, holding up
     * what depends on it, and nothing else.
     */
    List<Chosen> choose(List<PeeringOutboxStore.Pending> queued, java.time.Instant now, int limit, Set<UUID> unsentContent) {
        Set<String> held = new HashSet<>();
        Map<String, List<UUID>> inBatch = new HashMap<>();
        List<Chosen> chosen = new ArrayList<>();
        for (var it = queued.iterator(); it.hasNext() && chosen.size() < limit; ) {
            PeeringOutboxStore.Pending p = it.next();
            Scope scope = of(p);
            boolean due = p.due(now) && !needsUnsent(p, unsentContent);
            if (!due || scope.all().stream().anyMatch(held::contains)) {
                held.addAll(scope.touches());
            } else {
                Set<UUID> after = new LinkedHashSet<>();
                for (String key : scope.all()) after.addAll(inBatch.getOrDefault(key, List.of()));
                chosen.add(new Chosen(p, after));
                for (String key : scope.touches()) inBatch.computeIfAbsent(key, _ -> new ArrayList<>()).add(p.id());
            }
        }
        return chosen;
    }

    private Set<String> settledTouches(PeeringOutboxStore.Pending p) {
        Set<String> touches = new java.util.HashSet<>();
        touches.add(ITEM + p.originItemId());
        if (p.payload() != null) {
            var binaries = objectMapper.readTree(p.payload()).path("binaries");
            binaries.forEach(b -> touches.add(BINARY + b.asString()));
        }
        return touches;
    }

    private boolean needsUnsent(PeeringOutboxStore.Pending p, Set<UUID> unsent) {
        if (unsent.isEmpty()) return false;
        return switch (p.kind()) {
            case BINARY_LINKED -> unsent.contains(asUuid(field(p, "binaryId")));
            case DERIVED_LINKED -> unsent.contains(asUuid(field(p, "binaryA"))) || unsent.contains(asUuid(field(p, "binaryB")));
            default -> false;
        };
    }

    private static UUID asUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return new UUID(0, 0);
        }
    }

    private String field(PeeringOutboxStore.Pending p, String name) {
        JsonNode node = p.payload() == null ? null : objectMapper.readTree(p.payload()).get(name);
        return node == null ? "?" + p.id() : node.asString();
    }
}
