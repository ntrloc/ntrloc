/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisions;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions;
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisionStore.Revision;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * An item's cardinality revision per perspective: the newest revision of the perspective's limits its link count meets,
 * from its own on. Used by validation (to refuse a link count change) and by the coordinator (to record where link
 * writes leave each end).
 *
 * <p>A link count change is judged by the item's own revision, as property writes are: a change that
 * leaves the count meeting its own revision or a later one is allowed, and moves it to the newest it meets. A lowered
 * maximum always ratchets: adding a link never takes the count past the latest maximum, whatever the item's revision.
 * An item that doesn't meet its own revision yet (a perspective it gained from a trait, with a minimum) may move
 * toward it: only a removal can leave it short of a minimum, and only an addition can take it past a maximum.
 * A minimum on create is a ratchet too, taken from the item's own revision as required on create is:
 * existing items meet it without the links, but no removal leaves an item below it.
 */
@Component
public class ItemCardinality {

    private final ConformanceRegister conformance;
    private final RegisterStoreReader register;
    private final CardinalityRevisions revisions;
    private final StructuralRevisions structuralRevisions;

    /**
     * Creates the judge.
     *
     * @param conformance the items' conformance
     * @param register reads links
     * @param revisions cardinality revisions
     * @param structuralRevisions structural revisions
     */
    public ItemCardinality(ConformanceRegister conformance, RegisterStoreReader register, CardinalityRevisions revisions,
                           StructuralRevisions structuralRevisions) {
        this.conformance = conformance;
        this.register = register;
        this.revisions = revisions;
        this.structuralRevisions = structuralRevisions;
    }

    /**
     * Why a change leaving {@code count} links refuses: short of {@code min}, or past {@code max}.
     *
     * @param belowMinimum whether it's short of the minimum, rather than past the maximum
     * @param limit the limit
     */
    public record Refusal(boolean belowMinimum, int limit) {}

    /**
     * Whether an existing item's link count on the perspective may go from {@code before} to {@code after}.
     *
     * @param itemId the item
     * @param perspectiveId the perspective
     * @param before its link count before
     * @param after its link count after
     * @return why it may not, or empty
     */
    public Optional<Refusal> judgeChange(UUID itemId, UUID perspectiveId, int before, int after) {
        int own = conformance.cardinality(itemId).getOrDefault(perspectiveId, 0);
        List<Revision> from = revisions.from(perspectiveId, Math.max(own, 1));
        if (from.isEmpty()) return Optional.empty();
        Revision latest = from.getLast();
        boolean adding = after > before;
        if (adding && latest.max() != null && after > latest.max()) return Optional.of(new Refusal(false, latest.max()));
        Revision first = from.getFirst();
        if (!adding && first.minOnCreate() && after < first.min()) return Optional.of(new Refusal(true, first.min()));
        if (CardinalityRevisions.newestMet(from, own, after).isPresent()) return Optional.empty();
        if (!adding && after < first.min()) return Optional.of(new Refusal(true, first.min()));
        if (adding && first.max() != null && after > first.max()) return Optional.of(new Refusal(false, first.max()));
        return Optional.empty();
    }

    /**
     * Link counts a transaction changed, per item: perspectives to count, and a new item's perspectives with no links.
     *
     * @param counted perspectives to count, by item
     * @param unlinked a new item's perspectives with no links, by item
     */
    public record Changed(Map<UUID, Set<UUID>> counted, Map<UUID, Set<UUID>> unlinked) {}

    /**
     * Records where a transaction's writes leave each item's perspectives, judged as they post, holding each item's
     * conformance row: a count depends on every write committed to the item, so it's judged against the committed
     * links, never concluded ahead. A count meeting none of the item's revisions (two requests racing for the last
     * link) leaves it where it was: conformance never goes back.
     *
     * @param changed what the transaction changed
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void post(Changed changed) {
        Set<UUID> items = new TreeSet<>(changed.counted().keySet());
        items.addAll(changed.unlinked().keySet());
        if (items.isEmpty()) return;
        long judgedAt = structuralRevisions.currentSchemaRevision();
        Map<UUID, List<Revision>> revisionsOf = new HashMap<>();
        for (UUID itemId : items) {
            Map<UUID, Integer> own = conformance.lockCardinality(itemId);
            Map<UUID, Integer> reached = new HashMap<>();
            Map<UUID, Integer> counts = new HashMap<>();
            changed.unlinked().getOrDefault(itemId, Set.of()).forEach(p -> counts.put(p, 0));
            changed.counted().getOrDefault(itemId, Set.of()).forEach(p -> counts.put(p, register.countLinksForPerspective(itemId, p)));
            counts.forEach((perspectiveId, count) -> {
                int from = own.getOrDefault(perspectiveId, 0);
                CardinalityRevisions.newestMet(revisionsOf.computeIfAbsent(perspectiveId, p -> revisions.from(p, 1)), from, count)
                        .filter(r -> r > from).ifPresent(r -> reached.put(perspectiveId, r));
            });
            conformance.putCardinality(itemId, reached, judgedAt);
        }
    }
}
