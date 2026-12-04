package org.ntrloc.graph.db.coordinator;

import org.ntrloc.graph.access.Pipeline;
import org.ntrloc.graph.access.PipelineEvaluator;
import org.ntrloc.graph.access.PipelineSource;
import org.ntrloc.graph.access.WatchDerivation;
import org.ntrloc.graph.db.partition.ledger.ItemCreateEntry;
import org.ntrloc.graph.db.partition.ledger.ItemUpdateEntry;
import org.ntrloc.graph.db.partition.ledger.LedgerEntry;
import org.ntrloc.graph.db.partition.ledger.LedgerStoreReader;
import org.ntrloc.graph.db.partition.ledger.ManuallyAppliedCategory;
import org.ntrloc.graph.db.partition.ledger.CategoryAttribution;
import org.ntrloc.graph.db.partition.ledger.PipelineAppliedCategory;
import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.springframework.stereotype.Service;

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

    public PipelineCategoryDecisionService(PipelineSource pipelineSource, RegisterStoreReader registerStore,
                                          LedgerStoreReader ledgerStore) {
        this.pipelineSource = pipelineSource;
        this.registerStore = registerStore;
        this.ledgerStore = ledgerStore;
    }

    /** Pure: returns entries with categoriesAdded/categoriesRemoved (or initialCategories) enriched wherever a pipeline watching one of this entry's actually-changed facts has a changed decision. Entries touching nothing any bound pipeline watches pass through unchanged. */
    public List<LedgerEntry> enrichWithPipelineDecisions(List<LedgerEntry> entries) {
        return entries.stream().map(this::enrichEntry).toList();
    }

    private LedgerEntry enrichEntry(LedgerEntry entry) {
        return switch (entry) {
            case ItemCreateEntry e -> enrichCreate(e);
            case ItemUpdateEntry e -> enrichUpdate(e);
            default -> entry;
        };
    }

    // Everything a create sets is, by definition, newly "changed" -- there's no prior state to
    // diff against. ITEM_CREATED is always included too, so an unconditional pipeline (no real
    // signals at all, see WatchDerivation) -- which only ever watches that sentinel -- gets its one
    // and only trigger here. An update never includes it (see changedFacts(ItemUpdateEntry) below):
    // such a pipeline has nothing that could ever change its decision after creation.
    private Set<UUID> changedFacts(ItemCreateEntry e) {
        Set<UUID> facts = new HashSet<>(e.properties().keySet());
        facts.addAll(e.initialStates().keySet());
        facts.add(WatchDerivation.ITEM_CREATED);
        return facts;
    }

    private Set<UUID> changedFacts(ItemUpdateEntry e) {
        Set<UUID> facts = new HashSet<>(e.properties().keySet());
        facts.addAll(e.stateChanges().keySet());
        facts.addAll(e.stateMachinesEnded());
        return facts;
    }

    private ItemCreateEntry enrichCreate(ItemCreateEntry e) {
        Set<UUID> changedFacts = changedFacts(e);
        if (changedFacts.isEmpty()) return e;
        List<Pipeline> pipelines = pipelineSource.pipelinesWatching(e.itemTypeId(), changedFacts);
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
        return new ItemCreateEntry(e.itemId(), e.itemTypeId(), e.properties(), e.initialStates(), merged);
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
        collectPipelineDecisions(pipelines, merged, e.itemId(), currentPipelineAttribution, toAdd, toRemove);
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
        UUID itemTypeId = registerStore.findItemTypeId(itemId).orElse(null);
        if (itemTypeId == null) return Optional.empty();
        List<Pipeline> pipelines = pipelineSource.pipelinesFor(itemTypeId);
        if (pipelines.isEmpty()) return Optional.empty();

        Map<UUID, Object> current = registerStore.resolveMergedPropertiesById(itemId, itemTypeId, Map.of());
        Set<CategoryAttribution> toAdd = new HashSet<>();
        Set<CategoryAttribution> toRemove = new HashSet<>();
        collectPipelineDecisions(pipelines, current, itemId, replayCurrentPipelineAttribution(itemId), toAdd, toRemove);
        if (toAdd.isEmpty() && toRemove.isEmpty()) return Optional.empty();
        return Optional.of(new ItemUpdateEntry(itemId, Map.of(), Map.of(), Set.of(), toAdd, toRemove));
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
                                           Map<UUID, UUID> currentPipelineAttribution,
                                           Set<CategoryAttribution> toAdd, Set<CategoryAttribution> toRemove) {
        for (Pipeline pipeline : pipelines) {
            Set<UUID> desired = PipelineEvaluator.evaluate(pipeline, merged, itemId, registerStore);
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
        Map<UUID, UUID> current = new HashMap<>();
        for (LedgerEntry entry : ledgerStore.readItemStream(itemId)) {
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
