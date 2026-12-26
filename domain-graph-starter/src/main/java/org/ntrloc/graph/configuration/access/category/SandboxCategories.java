/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.configuration.sandbox.SandboxRecord;
import org.ntrloc.graph.configuration.sandbox.SandboxScope;
import org.ntrloc.graph.configuration.sandbox.SandboxStoreReader;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.runtime.background.BackgroundTask;
import org.ntrloc.graph.runtime.background.BackgroundWorkSource;
import org.ntrloc.graph.runtime.background.BackgroundWorkStatus;
import org.ntrloc.graph.configuration.access.category.SandboxCategoryStore.TypeWork;
import org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelineService;
import org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelines;
import org.ntrloc.graph.configuration.access.pipeline.PipelineCategoryDecisionService;
import org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStoreReader;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;
import org.ntrloc.graph.inventory.item.CategorySource;
import org.ntrloc.graph.runtime.error.FailureReasons;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.time.OffsetDateTime;
import org.springframework.lang.Nullable;
import com.fasterxml.jackson.annotation.JsonTypeName;

/**
 * Items' categories in a sandbox. For each type whose pipeline the sandbox's changeset changes, the sandbox holds every
 * item's categories itself, as live would have them once the change were applied and recalculated; reads of other types
 * use live's. Live is never written, waited on or told.
 *
 * The work is a background task, after live's own, a batch at a time for one sandbox, which the batch locks (SKIP
 * LOCKED, so nodes share sandboxes). In order: hold, restart or drop types as the changeset's pipelines say; take in
 * live's edits from its ledger (queued per item); work the queue; work a type's pass. Each batch is one transaction, so
 * a node that dies loses only its batch; working out an item twice gives the same rows.
 */
@Service
@Order(10)
public class SandboxCategories implements BackgroundTask, BackgroundWorkSource {

    private static final Logger LOG = LoggerFactory.getLogger(SandboxCategories.class);
    private static final int LEDGER_BATCH = 500;

    /**
     * A type the changeset changes, and how far the sandbox has got with it.
     *
     * @param itemTypeId the item type
     * @param itemTypeName its name
     * @param starting whether its copy of live's categories isn't made yet
     * @param itemsLeft how many are left
     * @param itemsDiffering how many items' categories differ from live's
     */
    public record TypeStatus(UUID itemTypeId, String itemTypeName, boolean starting, long itemsLeft, long itemsDiffering) {}

    /**
     * What the sandbox is still working out, for the notice under the header.
     *
     * @param evaluating whether there is work left
     * @param itemsLeft how many items are left in all
     * @param types the types
     */
    public record Status(boolean evaluating, long itemsLeft, List<TypeStatus> types) {}

    private final SandboxCategoryStore store;
    private final SandboxStoreReader sandboxes;
    private final ChangesetPipelineService changesetPipelines;
    private final ChangesetCategoryService changesetCategories;
    private final CategoryDecisionPipelineStoreReader livePipelines;
    private final PipelineCategoryDecisionService decisions;
    private final TransactionTemplate batchTransaction;
    private final TransactionTemplate itemTransaction;
    private final int batchSize;
    private final Duration ledgerSettle;
    private final Duration ledgerAbandon;

    /**
     * Creates the service.
     *
     * @param store the sandbox's categories
     * @param sandboxes reads sandboxes
     * @param changesetPipelines the changeset's pipelines
     * @param changesetCategories the changeset's categories
     * @param livePipelines live's pipelines
     * @param decisions decides categories
     * @param transactions runs each batch in its own transaction
     * @param batchSize how many items a batch does
     * @param ledgerSettle how long before a ledger entry is settled
     * @param ledgerAbandon how long before an uncommitted ledger entry is given up on
     */
    public SandboxCategories(SandboxCategoryStore store, SandboxStoreReader sandboxes, ChangesetPipelineService changesetPipelines,
                             ChangesetCategoryService changesetCategories, CategoryDecisionPipelineStoreReader livePipelines,
                             PipelineCategoryDecisionService decisions, PlatformTransactionManager transactions,
                             @Value("${ntrloc.background.batch-size:50}") int batchSize,
                             @Value("${ntrloc.sandbox.ledger-settle:PT5S}") Duration ledgerSettle,
                             @Value("${ntrloc.sandbox.ledger-abandon:PT1M}") Duration ledgerAbandon) {
        this.store = store;
        this.sandboxes = sandboxes;
        this.changesetPipelines = changesetPipelines;
        this.changesetCategories = changesetCategories;
        this.livePipelines = livePipelines;
        this.decisions = decisions;
        this.batchSize = batchSize;
        this.ledgerSettle = ledgerSettle;
        this.ledgerAbandon = ledgerAbandon;
        this.batchTransaction = new TransactionTemplate(transactions);
        this.itemTransaction = new TransactionTemplate(transactions);
        this.itemTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    // --- Reading ---

    /**
     * Where the sandbox's reads take items' categories from.
     *
     * @param scope the sandbox; null for live
     * @return the source
     */
    public CategorySource categorySource(SandboxScope scope) {
        UUID changesetId = scope.changesetId();
        if (changesetId == null) return CategorySource.Live.INSTANCE;
        Map<UUID, String> names = changesetCategories.categories(changesetId).categories().stream()
                .collect(Collectors.toMap(CategoryRecord::id, CategoryRecord::name));
        return new CategorySource.Sandbox(scope.sandboxId(), store.heldTypeIds(scope.sandboxId()), names);
    }

    /**
     * What the sandbox is still working out.
     *
     * @param scope the sandbox; null for live
     * @return the status
     */
    public Status status(SandboxScope scope) {
        UUID changesetId = scope.changesetId();
        if (changesetId == null) return new Status(false, 0, List.of());
        Map<UUID, TypeWork> passes = store.passes(scope.sandboxId()).stream().collect(Collectors.toMap(TypeWork::itemTypeId, t -> t));
        List<TypeStatus> types = new ArrayList<>();
        for (UUID itemTypeId : wanted(changesetId).keySet()) {
            TypeWork pass = passes.get(itemTypeId);
            if (pass == null) {
                types.add(new TypeStatus(itemTypeId, store.itemTypeName(itemTypeId), true, 0, 0));
            } else {
                long left = pass.itemsLeft() + store.queuedFor(scope.sandboxId(), itemTypeId);
                types.add(new TypeStatus(itemTypeId, pass.itemTypeName(), false, left, store.itemsDiffering(scope.sandboxId(), itemTypeId)));
            }
        }
        types.sort((a, b) -> a.itemTypeName().compareTo(b.itemTypeName()));
        long left = types.stream().mapToLong(TypeStatus::itemsLeft).sum();
        return new Status(types.stream().anyMatch(t -> t.starting() || t.itemsLeft() > 0), left, types);
    }

    /**
     * A sandbox with work in flight: each type it's working out, and the live edits it has yet to take in.
     *
     * @param label what the card shows when it doesn't know the kind
     * @param scope the sandbox; null for live
     * @param startedAt when it started
     * @param progressedAt when it last moved
     * @param done how many items are done
     * @param total how many there are
     * @param sandboxId the sandbox
     * @param sandboxName its name
     * @param types each type it is working out
     * @param itemsQueued live edits it has yet to take in
     * @param failures how many items it couldn't do
     */
    @JsonTypeName("sandbox-categories")
    public record WorkStatus(String label, UUID scope, OffsetDateTime startedAt, @Nullable OffsetDateTime progressedAt, Long done,
                             Long total, UUID sandboxId, String sandboxName, List<TypeWork> types, long itemsQueued, long failures)
            implements BackgroundWorkStatus {
        static WorkStatus of(UUID sandboxId, String sandboxName, List<TypeWork> types, long itemsQueued, OffsetDateTime startedAt,
                             @Nullable OffsetDateTime progressedAt, long failures) {
            long done = types.stream().mapToLong(TypeWork::itemsDone).sum();
            long left = types.stream().mapToLong(TypeWork::itemsLeft).sum() + itemsQueued;
            return new WorkStatus("Working out the categories in sandbox " + sandboxName, sandboxId, startedAt, progressedAt, done,
                    done + left, sandboxId, sandboxName, types, itemsQueued, failures);
        }
    }

    @Override
    public List<BackgroundWorkStatus> backgroundWork() {
        List<BackgroundWorkStatus> work = new ArrayList<>();
        for (SandboxCategoryStore.Summary s : store.summaries()) {
            List<TypeWork> types = new ArrayList<>(store.passes(s.sandboxId()).stream().filter(t -> t.itemsLeft() > 0).toList());
            Optional<UUID> changesetId = sandboxes.find(s.sandboxId()).map(SandboxRecord::changesetId);
            Set<UUID> held = store.heldTypeIds(s.sandboxId());
            changesetId.ifPresent(c -> wanted(c).keySet().stream().filter(t -> !held.contains(t))
                    .forEach(t -> types.add(new TypeWork(t, store.itemTypeName(t), true, 0, 0))));
            if (!types.isEmpty() || s.itemsQueued() > 0) {
                work.add(WorkStatus.of(s.sandboxId(), s.sandboxName(), types, s.itemsQueued(), s.startedAt(), s.progressedAt(), s.failures()));
            }
        }
        return work;
    }

    // --- Working ---

    @Override
    public boolean workOneBatch() {
        batchTransaction.executeWithoutResult(_ -> store.startNewSandboxes());
        int candidates = store.syncCount();
        for (int i = 0; i < candidates; i++) {
            Boolean worked = batchTransaction.execute(_ -> store.claimNext().map(this::work).orElse(null));
            if (worked == null) return false;
            if (worked) return true;
        }
        return false;
    }

    private boolean work(SandboxCategoryStore.Sync sync) {
        UUID sandboxId = sync.sandboxId();
        Optional<SandboxRecord> sandbox = sandboxes.find(sandboxId);
        if (sandbox.isEmpty() || sandbox.get().status() != SandboxRecord.Status.OPEN || sandbox.get().changesetId() == null) {
            store.dropSandbox(sandboxId);
            return true;
        }
        Map<UUID, Pipeline> wanted = wanted(sandbox.get().changesetId());
        Map<UUID, SandboxCategoryStore.HeldType> held = new LinkedHashMap<>();
        store.heldTypes(sandboxId).forEach(t -> held.put(t.itemTypeId(), t));
        boolean worked = keepTypes(sandboxId, wanted, held)
                || takeInLiveEdits(sync)
                || workQueue(sandboxId, held)
                || workPass(sandboxId, held);
        if (worked) store.touch(sandboxId);
        return worked;
    }

    /**
     * The types the changeset's pipelines change, each under the changeset's pipeline. One that's the same as live's is
     * left to live.
     */
    private Map<UUID, Pipeline> wanted(UUID changesetId) {
        Map<UUID, Pipeline> wanted = new LinkedHashMap<>();
        for (ChangesetPipelines.Entry entry : changesetPipelines.pipelines(changesetId).byItemType().values()) {
            if (!entry.changed()) continue;
            Pipeline live = livePipelines.findByItemTypeId(entry.itemTypeId()).map(CategoryDecisionPipelineStoreReader.PipelineRecord::pipeline).orElse(null);
            if (!entry.pipeline().equals(live)) wanted.put(entry.itemTypeId(), entry.pipeline());
        }
        return wanted;
    }

    /** Drops and restarts first; then holds at most one new type per batch, as its copy of live's rows may be large. */
    private boolean keepTypes(UUID sandboxId, Map<UUID, Pipeline> wanted, Map<UUID, SandboxCategoryStore.HeldType> held) {
        boolean changed = false;
        for (SandboxCategoryStore.HeldType type : List.copyOf(held.values())) {
            Pipeline pipeline = wanted.get(type.itemTypeId());
            if (pipeline == null) {
                store.dropType(sandboxId, type.itemTypeId());
                held.remove(type.itemTypeId());
                changed = true;
            } else if (!pipeline.equals(type.pipeline())) {
                store.restartType(sandboxId, type.itemTypeId(), pipeline);
                changed = true;
            }
        }
        if (changed) return true;
        for (Map.Entry<UUID, Pipeline> type : wanted.entrySet()) {
            if (!held.containsKey(type.getKey())) {
                store.holdType(sandboxId, type.getKey(), type.getValue());
                return true;
            }
        }
        return false;
    }

    /**
     * Reads live's ledger past the sandbox's position and queues the items of the types it holds. Stops at an entry
     * that may still commit, or that's too recent for every entry before it to have appeared.
     */
    private boolean takeInLiveEdits(SandboxCategoryStore.Sync sync) {
        long position = sync.ledgerPosition();
        Set<UUID> changed = new HashSet<>();
        for (SandboxCategoryStore.LedgerMark mark : store.ledgerAfter(position, LEDGER_BATCH, ledgerSettle, ledgerAbandon)) {
            if (!mark.settled() || (!mark.committed() && !mark.abandoned())) break;
            if (mark.committed()) changed.add(mark.itemId());
            position = mark.sequenceNumber();
        }
        if (position == sync.ledgerPosition()) return false;
        store.advanceLedger(sync.sandboxId(), position);
        return store.enqueue(sync.sandboxId(), changed) > 0;
    }

    private boolean workQueue(UUID sandboxId, Map<UUID, SandboxCategoryStore.HeldType> held) {
        List<SandboxCategoryStore.Queued> queued = store.queued(sandboxId, batchSize);
        for (SandboxCategoryStore.Queued item : queued) {
            SandboxCategoryStore.HeldType type = held.get(item.itemTypeId());
            if (type != null) workOut(sandboxId, type, item.itemId());
            store.dequeue(sandboxId, item.itemId());
        }
        return !queued.isEmpty();
    }

    private boolean workPass(UUID sandboxId, Map<UUID, SandboxCategoryStore.HeldType> held) {
        SandboxCategoryStore.HeldType type = held.values().stream().filter(t -> !t.passDone()).findFirst().orElse(null);
        if (type == null) return false;
        List<UUID> items = store.itemsAfter(type.itemTypeId(), type.afterItemId(), batchSize);
        if (items.isEmpty()) {
            store.finishPass(sandboxId, type.itemTypeId());
            return true;
        }
        int changed = 0;
        for (UUID itemId : items) {
            if (workOut(sandboxId, type, itemId)) changed++;
        }
        store.advancePass(sandboxId, type.itemTypeId(), items.getLast(), items.size(), changed, items.size() < batchSize);
        return true;
    }

    /** In a savepoint, so an item that fails is recorded and skipped without spoiling the batch. */
    private boolean workOut(UUID sandboxId, SandboxCategoryStore.HeldType type, UUID itemId) {
        try {
            return Boolean.TRUE.equals(itemTransaction.execute(_ -> {
                Optional<Set<UUID>> categories = decisions.categoriesUnder(itemId, type.pipeline());
                if (categories.isEmpty()) {
                    store.removeItem(sandboxId, itemId);
                    return false;
                }
                return store.setCategories(sandboxId, type.itemTypeId(), itemId, categories.get());
            }));
        } catch (RuntimeException e) {
            String reference = FailureReasons.reference();
            LOG.warn("Couldn't work out the categories of item {} in sandbox {} (reference {})", itemId, sandboxId, reference, e);
            store.recordFailure(sandboxId, type.itemTypeId(), itemId, FailureReasons.reason(e, "Its categories couldn't be worked out.", reference));
            return false;
        }
    }
}
