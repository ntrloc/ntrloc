/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.FactResolver;
import org.ntrloc.graph.configuration.access.lang.ReadPaths;
import org.ntrloc.graph.inventory.item.ledger.CategoryAttribution;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreReader;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ManuallyAppliedCategory;
import org.ntrloc.graph.inventory.item.ledger.PipelineAppliedCategory;
import org.ntrloc.graph.inventory.item.RegisterLinkEndpoint;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Evaluates the pipelines watching a fact a ledger entry changes, against the item as it's about to be, and folds their
 * category decisions into that same entry; called from prepare(), before the append. A pipeline watching nothing that
 * changed isn't even read.
 */
@Service
public class PipelineCategoryDecisionService {

    private final PipelineSource pipelineSource;
    private final RegisterStoreReader registerStore;
    private final LedgerStoreReader ledgerStore;
    private final PipelineReach reach;

    /**
     * Creates the service.
     *
     * @param pipelineSource finds pipelines
     * @param registerStore reads items
     * @param ledgerStore reads the ledger
     * @param reach finds items reached through changed links
     */
    public PipelineCategoryDecisionService(PipelineSource pipelineSource, RegisterStoreReader registerStore,
                                          LedgerStoreReader ledgerStore, PipelineReach reach) {
        this.pipelineSource = pipelineSource;
        this.registerStore = registerStore;
        this.ledgerStore = ledgerStore;
        this.reach = reach;
    }

    /**
     * The entries with each changed item's categories decided by its type's pipeline when it watches what changed (a
     * new item: whatever it watches), and each other item whose pipeline reads a change on another item or a link
     * (PipelineReach) decided again: folded into its entry, or a new entry of its own. Writes
     * nothing. linkEnds: see {@link #linkEnds}; null decides only the entries' own items, reaching no others.
     *
     * @param entries the entries
     * @param linkEnds the ends of links the entries make or remove; null for only their own items
     * @return the entries, with categories decided
     */
    public List<LedgerEntry> enrichWithPipelineDecisions(List<LedgerEntry> entries, @Nullable List<RegisterLinkEndpoint> linkEnds) {
        List<LedgerEntry> enriched = new ArrayList<>(entries.stream().map(this::enrichEntry).toList());
        if (linkEnds == null) return enriched;
        Set<UUID> settled = new HashSet<>();
        for (LedgerEntry entry : entries) {
            switch (entry) {
                case ItemCreateEntry e -> settled.add(e.itemId());
                case ItemDeleteEntry e -> settled.add(e.itemId());
                default -> { /* still open to a decision */ }
            }
        }
        List<UUID> reached = reach.itemsReached(entries, linkEnds).stream().filter(settled::add).toList();
        recalculations(reached).forEach(decided -> fold(enriched, decided));
        return enriched;
    }

    /**
     * Each end of every link the entries make or remove; read before a removed link is gone.
     *
     * @param entries the entries
     * @return the ends
     */
    public List<RegisterLinkEndpoint> linkEnds(List<LedgerEntry> entries) {
        List<RegisterLinkEndpoint> ends = new ArrayList<>();
        for (LedgerEntry entry : entries) {
            switch (entry) {
                case ItemLinkCreateEntry e -> {
                    ends.add(new RegisterLinkEndpoint(e.endpointA().perspectiveId(), e.endpointA().itemId()));
                    ends.add(new RegisterLinkEndpoint(e.endpointB().perspectiveId(), e.endpointB().itemId()));
                }
                case ItemLinkDeleteEntry e -> ends.addAll(registerStore.findLinkEndpoints(e.linkId()));
                default -> { /* no link made or removed */ }
            }
        }
        return ends;
    }

    /** A decision for an item: into its own entry in the transaction, or as an entry of its own. */
    private static void fold(List<LedgerEntry> entries, ItemUpdateEntry decided) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i) instanceof ItemUpdateEntry e && e.itemId().equals(decided.itemId())) {
                Set<CategoryAttribution> added = new HashSet<>(e.categoriesAdded());
                added.addAll(decided.categoriesAdded());
                Set<CategoryAttribution> removed = new HashSet<>(e.categoriesRemoved());
                removed.addAll(decided.categoriesRemoved());
                entries.set(i, new ItemUpdateEntry(e.itemId(), e.properties(), e.stateChanges(), e.stateMachinesEnded(), added, removed));
                return;
            }
        }
        entries.add(decided);
    }

    private LedgerEntry enrichEntry(LedgerEntry entry) {
        return switch (entry) {
            case ItemCreateEntry e -> enrichCreate(e);
            case ItemUpdateEntry e -> enrichUpdate(e);
            default -> entry;
        };
    }

    private Set<UUID> changedFacts(ItemUpdateEntry e) {
        Set<UUID> facts = new HashSet<>(e.properties().keySet());
        facts.addAll(e.stateChanges().keySet());
        facts.addAll(e.stateMachinesEnded());
        return facts;
    }

    /**
     * Everything about a new item is new -- its links made in the same transaction too -- so its type's pipeline decides,
     * whatever it watches.
     */
    private ItemCreateEntry enrichCreate(ItemCreateEntry e) {
        Optional<Pipeline> pipeline = pipelineSource.pipelineFor(e.itemTypeId());
        if (pipeline.isEmpty()) return e;

        // A brand-new item carries no categories yet and has no ledger history to replay -- every
        // pipeline decision here can only ever be an add.
        Set<UUID> decided = PipelineEvaluator.evaluate(pipeline.get(), e.properties(), e.itemId(), registerStore);
        if (decided.isEmpty()) return e;
        Set<CategoryAttribution> merged = new HashSet<>(e.initialCategories());
        decided.forEach(categoryId -> merged.add(new PipelineAppliedCategory(categoryId)));
        return e.withInitialCategories(merged);
    }

    private ItemUpdateEntry enrichUpdate(ItemUpdateEntry e) {
        Set<UUID> changedFacts = changedFacts(e);
        if (changedFacts.isEmpty()) return e;

        UUID itemTypeId = registerStore.findItemTypeId(e.itemId()).orElse(null);
        if (itemTypeId == null) return e; // defensive only -- an update always targets an existing, already-typed item

        Optional<Pipeline> pipeline = pipelineSource.pipelineWatching(itemTypeId, changedFacts);
        if (pipeline.isEmpty()) return e;

        Map<UUID, Object> merged = registerStore.resolveMergedPropertiesById(e.itemId(), itemTypeId, e.properties());

        Set<CategoryAttribution> toAdd = new HashSet<>();
        Set<CategoryAttribution> toRemove = new HashSet<>();
        decide(pipeline.get(), merged, e.itemId(), heldByPipeline(e.itemId()), registerStore, toAdd, toRemove);
        if (toAdd.isEmpty() && toRemove.isEmpty()) return e;

        Set<CategoryAttribution> categoriesAdded = new HashSet<>(e.categoriesAdded());
        categoriesAdded.addAll(toAdd);
        Set<CategoryAttribution> categoriesRemoved = new HashSet<>(e.categoriesRemoved());
        categoriesRemoved.addAll(toRemove);
        return new ItemUpdateEntry(e.itemId(), e.properties(), e.stateChanges(), e.stateMachinesEnded(), categoriesAdded, categoriesRemoved);
    }

    /**
     * Recalculating an existing item's categories, on request: its type's pipeline decides again
     * from the item as it is now, and whatever differs from what the pipeline applied before is the entry
     * returned (categories only), or empty when nothing would change. For an item last changed before a
     * pipeline existed or changed, which a pipeline otherwise only revisits when something it watches changes.
     *
     * @param itemId the item
     * @return the entry, or empty
     */
    public Optional<ItemUpdateEntry> recalculation(UUID itemId) {
        return recalculations(List.of(itemId)).stream().findFirst();
    }

    /** recalculation for many items at once, reading in batches: those whose categories would change. */
    List<ItemUpdateEntry> recalculations(Collection<UUID> itemIds) {
        Map<UUID, Optional<Pipeline>> pipelineByType = new HashMap<>();
        Map<UUID, List<UUID>> itemsByType = new java.util.LinkedHashMap<>();
        Map<UUID, UUID> types = registerStore.itemTypeIds(itemIds);
        for (UUID item : itemIds) {
            UUID type = types.get(item);
            if (type != null && pipelineByType.computeIfAbsent(type, pipelineSource::pipelineFor).isPresent()) {
                itemsByType.computeIfAbsent(type, _ -> new ArrayList<>()).add(item);
            }
        }
        if (itemsByType.isEmpty()) return List.of();

        Map<UUID, Map<UUID, Object>> properties = new HashMap<>();
        PrefetchedFacts facts = new PrefetchedFacts(registerStore);
        itemsByType.forEach((type, items) -> {
            properties.putAll(registerStore.currentPropertiesById(type, items));
            facts.prefetch(items, ReadPaths.derive(pipelineByType.get(type).orElseThrow()));
        });
        Map<UUID, List<LedgerEntry>> streams = ledgerStore.readItemStreams(properties.keySet());

        List<ItemUpdateEntry> decided = new ArrayList<>();
        itemsByType.forEach((type, items) -> items.stream().filter(properties::containsKey).forEach(item -> {
            Set<CategoryAttribution> toAdd = new HashSet<>();
            Set<CategoryAttribution> toRemove = new HashSet<>();
            decide(pipelineByType.get(type).orElseThrow(), properties.get(item), item,
                    heldByPipeline(streams.getOrDefault(item, List.of())), facts, toAdd, toRemove);
            if (!toAdd.isEmpty() || !toRemove.isEmpty()) decided.add(new ItemUpdateEntry(item, Map.of(), Map.of(), Set.of(), toAdd, toRemove));
        }));
        return decided;
    }

    /**
     * The item's categories were {@code pipeline} its type's, applied and recalculated: live's, less what the pipeline gave it,
     * plus what {@code pipeline} decides from the item as it is now. Empty when the item is gone. Writes nothing.
     *
     * @param itemId the item
     * @param pipeline the pipeline
     * @return the categories, or empty
     */
    public Optional<Set<UUID>> categoriesUnder(UUID itemId, Pipeline pipeline) {
        UUID itemTypeId = registerStore.findItemTypeId(itemId).orElse(null);
        if (itemTypeId == null) return Optional.empty();
        Set<UUID> categories = new HashSet<>(registerStore.getCategoryIdsForItem(itemId));
        categories.removeAll(heldByPipeline(itemId));
        categories.addAll(PipelineEvaluator.evaluate(pipeline, registerStore.resolveMergedPropertiesById(itemId, itemTypeId, Map.of()), itemId,
                registerStore));
        return Optional.of(categories);
    }

    private static void decide(Pipeline pipeline, Map<UUID, Object> merged, UUID itemId, Set<UUID> heldByPipeline,
                               FactResolver facts, Set<CategoryAttribution> toAdd, Set<CategoryAttribution> toRemove) {
        Set<UUID> desired = PipelineEvaluator.evaluate(pipeline, merged, itemId, facts);
        for (UUID categoryId : desired) {
            if (!heldByPipeline.contains(categoryId)) toAdd.add(new PipelineAppliedCategory(categoryId));
        }
        for (UUID categoryId : heldByPipeline) {
            if (!desired.contains(categoryId)) toRemove.add(new PipelineAppliedCategory(categoryId));
        }
    }

    /** The categories the item holds because its pipeline gave them, from its ledger history; never those held manually. */
    private Set<UUID> heldByPipeline(UUID itemId) {
        return heldByPipeline(ledgerStore.readItemStream(itemId));
    }

    private static Set<UUID> heldByPipeline(List<LedgerEntry> itemStream) {
        Set<UUID> held = new HashSet<>();
        for (LedgerEntry entry : itemStream) {
            switch (entry) {
                case ItemCreateEntry e -> e.initialCategories().forEach(a -> attribute(held, a));
                case ItemUpdateEntry e -> {
                    e.categoriesAdded().forEach(a -> attribute(held, a));
                    e.categoriesRemoved().forEach(a -> held.remove(a.categoryId()));
                }
                default -> { /* carries no category changes */ }
            }
        }
        return held;
    }

    /** A manual assignment takes the category over from the pipeline. */
    private static void attribute(Set<UUID> held, CategoryAttribution attribution) {
        switch (attribution) {
            case PipelineAppliedCategory p -> held.add(p.categoryId());
            case ManuallyAppliedCategory m -> held.remove(m.categoryId());
        }
    }
}
