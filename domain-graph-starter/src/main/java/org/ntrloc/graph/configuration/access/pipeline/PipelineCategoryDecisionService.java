package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.predicate.FactResolver;
import org.ntrloc.graph.configuration.access.lang.predicate.Pipeline;
import org.ntrloc.graph.configuration.access.lang.predicate.PipelineEvaluator;
import org.ntrloc.graph.configuration.access.lang.predicate.PipelineSource;
import org.ntrloc.graph.configuration.access.lang.predicate.ReadPaths;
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

// Category decision pipeline evaluation -- the pipeline-model successor to the retired
// CategoryRuleEvaluationService/StateCategoryDecisionService. Evaluates every pipeline *watching* a
// fact that actually changed in this entry (see WatchDerivation / PipelineSource.pipelinesWatching)
// against that item's own about-to-be-committed properties, and folds the resulting category
// add/remove decision into the SAME ledger entry as the property change that triggered it -- called
// from LedgerRegisterCoordinatorImpl.prepare(), BEFORE the ledger append, same slot the retired
// mechanisms used and for the same reason (see that class's own git history).
//
// A pipeline bound to this item's type but watching only facts that didn't change here is never
// fetched, deserialized, or evaluated -- "bound to the type" and "relevant to this change" are
// different questions, and only the second one gates execution.
//
// registerStore doubles as PipelineEvaluator's FactResolver -- a CountedPredicate whose
// subject steps off a link (e.g. "do any of this item's photos have a portfolio in state X") now
// resolves through the same real register reads every other traversal in this class already uses,
// rather than ContextResolver's own still-standing StepToLink gap (reading a link's own properties,
// not stepping past it to an item) throwing UnsupportedOperationException.
@Service
public class PipelineCategoryDecisionService {

    private final PipelineSource pipelineSource;
    private final RegisterStoreReader registerStore;
    private final LedgerStoreReader ledgerStore;
    private final PipelineReach reach;

    public PipelineCategoryDecisionService(PipelineSource pipelineSource, RegisterStoreReader registerStore,
                                          LedgerStoreReader ledgerStore, PipelineReach reach) {
        this.pipelineSource = pipelineSource;
        this.registerStore = registerStore;
        this.ledgerStore = ledgerStore;
        this.reach = reach;
    }

    /**
     * The entries with each changed item's categories decided by the pipelines watching what changed (a new item:
     * all its type's), and each other item whose pipelines read a change on another item or a link
     * (PipelineReach) decided again by all of its type's: folded into its entry, or a new entry of its own. Writes
     * nothing. linkEnds: see {@link #linkEnds}; null decides only the entries' own items, reaching no others.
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

    /** Each end of every link the entries make or remove; read before a removed link is gone. */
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

    // A decision for an item: into its own entry in the transaction, or as an entry of its own.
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

    // Everything about a new item is new -- its links made in the same transaction too -- so every pipeline of its
    // type decides, whatever it watches.
    private ItemCreateEntry enrichCreate(ItemCreateEntry e) {
        List<Pipeline> pipelines = pipelineSource.pipelinesFor(e.itemTypeId());
        if (pipelines.isEmpty()) return e;

        // A brand-new item carries no categories yet and has no ledger history to replay -- every
        // pipeline decision here can only ever be an add.
        Set<CategoryAttribution> toAdd = new HashSet<>();
        for (Pipeline pipeline : pipelines) {
            for (UUID categoryId : PipelineEvaluator.evaluate(pipeline, e.properties(), e.itemId(), registerStore)) {
                toAdd.add(new PipelineAppliedCategory(categoryId, pipeline.id()));
            }
        }
        if (toAdd.isEmpty()) return e;
        Set<CategoryAttribution> merged = new HashSet<>(e.initialCategories());
        merged.addAll(toAdd);
        return e.withInitialCategories(merged);
    }

    private ItemUpdateEntry enrichUpdate(ItemUpdateEntry e) {
        Set<UUID> changedFacts = changedFacts(e);
        if (changedFacts.isEmpty()) return e;

        UUID itemTypeId = registerStore.findItemTypeId(e.itemId()).orElse(null);
        if (itemTypeId == null) return e; // defensive only -- an update always targets an existing, already-typed item

        List<Pipeline> pipelines = pipelineSource.pipelinesWatching(itemTypeId, changedFacts);
        if (pipelines.isEmpty()) return e;

        Map<UUID, Object> merged = registerStore.resolveMergedPropertiesById(e.itemId(), itemTypeId, e.properties());
        Map<UUID, UUID> currentPipelineAttribution = replayCurrentPipelineAttribution(e.itemId());

        Set<CategoryAttribution> toAdd = new HashSet<>();
        Set<CategoryAttribution> toRemove = new HashSet<>();
        collectPipelineDecisions(pipelines, merged, e.itemId(), currentPipelineAttribution, registerStore, toAdd, toRemove);
        if (toAdd.isEmpty() && toRemove.isEmpty()) return e;

        Set<CategoryAttribution> categoriesAdded = new HashSet<>(e.categoriesAdded());
        categoriesAdded.addAll(toAdd);
        Set<CategoryAttribution> categoriesRemoved = new HashSet<>(e.categoriesRemoved());
        categoriesRemoved.addAll(toRemove);
        return new ItemUpdateEntry(e.itemId(), e.properties(), e.stateChanges(), e.stateMachinesEnded(), categoriesAdded, categoriesRemoved);
    }

    /**
     * Recalculating an existing item's categories, on request: every pipeline bound to its type decides again
     * from the item as it is now, and whatever differs from what the pipelines applied before is the entry
     * returned (categories only), or empty when nothing would change. For an item last changed before a
     * pipeline existed or changed, which a pipeline otherwise only revisits when something it watches changes.
     */
    public Optional<ItemUpdateEntry> recalculation(UUID itemId) {
        return recalculations(List.of(itemId)).stream().findFirst();
    }

    /** recalculation for many items at once, reading in batches: those whose categories would change. */
    List<ItemUpdateEntry> recalculations(Collection<UUID> itemIds) {
        Map<UUID, List<Pipeline>> pipelinesByType = new HashMap<>();
        Map<UUID, List<UUID>> itemsByType = new java.util.LinkedHashMap<>();
        Map<UUID, UUID> types = registerStore.itemTypeIds(itemIds);
        for (UUID item : itemIds) {
            UUID type = types.get(item);
            if (type != null && !pipelinesByType.computeIfAbsent(type, pipelineSource::pipelinesFor).isEmpty()) {
                itemsByType.computeIfAbsent(type, _ -> new ArrayList<>()).add(item);
            }
        }
        if (itemsByType.isEmpty()) return List.of();

        Map<UUID, Map<UUID, Object>> properties = new HashMap<>();
        PrefetchedFacts facts = new PrefetchedFacts(registerStore);
        itemsByType.forEach((type, items) -> {
            properties.putAll(registerStore.currentPropertiesById(type, items));
            pipelinesByType.get(type).forEach(pipeline -> facts.prefetch(items, ReadPaths.derive(pipeline)));
        });
        Map<UUID, List<LedgerEntry>> streams = ledgerStore.readItemStreams(properties.keySet());

        List<ItemUpdateEntry> decided = new ArrayList<>();
        itemsByType.forEach((type, items) -> items.stream().filter(properties::containsKey).forEach(item -> {
            Set<CategoryAttribution> toAdd = new HashSet<>();
            Set<CategoryAttribution> toRemove = new HashSet<>();
            collectPipelineDecisions(pipelinesByType.get(type), properties.get(item), item,
                    pipelineAttribution(streams.getOrDefault(item, List.of())), facts, toAdd, toRemove);
            if (!toAdd.isEmpty() || !toRemove.isEmpty()) decided.add(new ItemUpdateEntry(item, Map.of(), Map.of(), Set.of(), toAdd, toRemove));
        }));
        return decided;
    }

    /**
     * The item's categories were `pipeline` its type's, applied and recalculated: live's, less what a pipeline gave
     * it, plus what `pipeline` decides from the item as it is now. Empty when the item is gone. Writes nothing (a
     * sandbox's categories, docs/ntrloc-changesets-plan.md step 5.7).
     */
    public Optional<Set<UUID>> categoriesUnder(UUID itemId, Pipeline pipeline) {
        UUID itemTypeId = registerStore.findItemTypeId(itemId).orElse(null);
        if (itemTypeId == null) return Optional.empty();
        Set<UUID> categories = new HashSet<>(registerStore.getCategoryIdsForItem(itemId));
        categories.removeAll(replayCurrentPipelineAttribution(itemId).keySet());
        categories.addAll(PipelineEvaluator.evaluate(pipeline, registerStore.resolveMergedPropertiesById(itemId, itemTypeId, Map.of()), itemId,
                registerStore));
        return Optional.of(categories);
    }

    private void collectPipelineDecisions(List<Pipeline> pipelines, Map<UUID, Object> merged, UUID itemId,
                                           Map<UUID, UUID> currentPipelineAttribution, FactResolver facts,
                                           Set<CategoryAttribution> toAdd, Set<CategoryAttribution> toRemove) {
        for (Pipeline pipeline : pipelines) {
            Set<UUID> desired = PipelineEvaluator.evaluate(pipeline, merged, itemId, facts);
            Set<UUID> currentlyHeld = currentlyHeldCategories(currentPipelineAttribution, pipeline.id());
            for (UUID categoryId : desired) {
                if (!currentlyHeld.contains(categoryId)) toAdd.add(new PipelineAppliedCategory(categoryId, pipeline.id()));
            }
            for (UUID categoryId : currentlyHeld) {
                if (!desired.contains(categoryId)) toRemove.add(new PipelineAppliedCategory(categoryId, pipeline.id()));
            }
        }
    }

    private static Set<UUID> currentlyHeldCategories(Map<UUID, UUID> currentPipelineAttribution, UUID pipelineId) {
        Set<UUID> currentlyHeld = new HashSet<>();
        currentPipelineAttribution.forEach((categoryId, pid) -> {
            if (pid.equals(pipelineId)) currentlyHeld.add(categoryId);
        });
        return currentlyHeld;
    }

    // Replays this item's committed ledger history to learn which pipeline (if any) currently
    // accounts for each PipelineAppliedCategory it carries -- an add records the attribution, a
    // remove (by this or any other source) clears it. Categories held manually, or not held at all,
    // never appear here, which is exactly right: this service only ever touches what a pipeline
    // itself previously asserted.
    private Map<UUID, UUID> replayCurrentPipelineAttribution(UUID itemId) {
        return pipelineAttribution(ledgerStore.readItemStream(itemId));
    }

    private Map<UUID, UUID> pipelineAttribution(List<LedgerEntry> itemStream) {
        Map<UUID, UUID> current = new HashMap<>();
        for (LedgerEntry entry : itemStream) {
            switch (entry) {
                case ItemCreateEntry e -> e.initialCategories().forEach(m -> putIfPipeline(current, m));
                case ItemUpdateEntry e -> {
                    e.categoriesAdded().forEach(m -> putIfPipeline(current, m));
                    e.categoriesRemoved().forEach(m -> current.remove(m.categoryId()));
                }
                default -> { /* carries no category changes */ }
            }
        }
        return current;
    }

    private void putIfPipeline(Map<UUID, UUID> current, CategoryAttribution attribution) {
        switch (attribution) {
            case PipelineAppliedCategory pam -> current.put(pam.categoryId(), pam.pipelineId());
            case ManuallyAppliedCategory m -> current.remove(m.categoryId());
        }
    }
}
