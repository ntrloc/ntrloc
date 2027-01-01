/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.ntrloc.graph.configuration.access.category.CategoryRecalculations;
import org.ntrloc.graph.runtime.background.BackgroundTask;
import org.ntrloc.graph.runtime.background.BackgroundWorkSource;
import org.ntrloc.graph.runtime.background.BackgroundWorkStatus;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister.Behind;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionsMade;
import org.ntrloc.graph.runtime.event.ClusterEventBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.time.OffsetDateTime;
import org.springframework.lang.Nullable;
import com.fasterxml.jackson.annotation.JsonTypeName;

/**
 * Promotion: after an item type gets a new structural revision, its items behind it whose values already meet a later
 * revision move up, in the conformance register only.
 *
 * A pass is a saved cursor over the type's items behind, worked a batch at a time by any node. A batch locks its pass
 * (SKIP LOCKED) and its items' conformance rows, reads their committed values, judges each the way a write is judged,
 * moves them with one update per revision reached, and moves the cursor, all in one transaction: a node that dies
 * mid-batch leaves nothing done, and the next batch does it. Items that can't move yet stay where they are.
 */
@Service
@Order(5)
public class ConformancePromotions implements BackgroundTask, BackgroundWorkSource {

    private static final Logger LOG = LoggerFactory.getLogger(ConformancePromotions.class);

    private final ConformancePromotionStore store;
    private final ConformanceRegister conformance;
    private final RegisterStoreReader register;
    private final StructuralRevisions revisions;
    private final ClusterEventBroadcaster events;
    private final TransactionTemplate batchTransaction;
    private final int batchSize;
    private final RevisionsInUseService revisionsInUse;

    /**
     * Creates the promotions.
     *
     * @param store the passes' cursors
     * @param conformance the items' conformance
     * @param register reads items' values
     * @param revisions structural revisions
     * @param events tells admins when work moves
     * @param transactions runs each batch in its own transaction
     * @param batchSize how many items a batch checks
     * @param revisionsInUse told when items move
     */
    public ConformancePromotions(ConformancePromotionStore store, ConformanceRegister conformance, RegisterStoreReader register,
                                 StructuralRevisions revisions, ClusterEventBroadcaster events, PlatformTransactionManager transactions,
                                 @Value("${ntrloc.background.promotion-batch-size:500}") int batchSize,
                                 RevisionsInUseService revisionsInUse) {
        this.store = store;
        this.conformance = conformance;
        this.register = register;
        this.revisions = revisions;
        this.events = events;
        this.batchTransaction = new TransactionTemplate(transactions);
        this.batchSize = batchSize;
        this.revisionsInUse = revisionsInUse;
    }

    /** Starts a pass for each type, in the schema change's transaction: it begins once that commits. */
    @EventListener
    void onStructuralRevisionsMade(StructuralRevisionsMade made) {
        made.itemTypeIds().forEach(type -> revisions.latest(type).ifPresent(latest -> store.start(type, latest.revision())));
        announceAfterCommit();
    }

    /**
     * Every pass under way.
     *
     * @return the passes
     */
    public List<ConformancePromotionStore.Pass> passes() {
        return store.passes();
    }

    /**
     * A pass moving items up to a revision.
     *
     * @param label what the card shows when it doesn't know the kind
     * @param scope the sandbox; null for live
     * @param startedAt when the pass started
     * @param progressedAt when it last moved
     * @param done how many items have been checked
     * @param total how many items there are to check
     * @param itemTypeId the item type
     * @param itemTypeName its name
     * @param toRevision the revision items are moved to
     * @param itemsChecked how many have been checked
     * @param itemsLeft how many are left
     * @param itemsPromoted how many have been moved
     */
    @JsonTypeName("conformance-promotion")
    public record WorkStatus(String label, @Nullable UUID scope, OffsetDateTime startedAt, @Nullable OffsetDateTime progressedAt,
                             Long done, Long total, UUID itemTypeId, String itemTypeName, int toRevision, long itemsChecked,
                             long itemsLeft, long itemsPromoted) implements BackgroundWorkStatus {
        static WorkStatus of(ConformancePromotionStore.Pass p) {
            return new WorkStatus("Moving " + p.itemTypeName() + " items to revision " + p.toRevision(), null, p.startedAt(), p.progressedAt(), p.itemsChecked(),
                    p.itemsChecked() + p.itemsLeft(), p.itemTypeId(), p.itemTypeName(), p.toRevision(), p.itemsChecked(), p.itemsLeft(), p.itemsPromoted());
        }
    }

    @Override
    public List<BackgroundWorkStatus> backgroundWork() {
        return passes().stream().<BackgroundWorkStatus>map(WorkStatus::of).toList();
    }

    @Override
    public boolean workOneBatch() {
        Boolean worked = batchTransaction.execute(_ -> {
            Optional<ConformancePromotionStore.Cursor> claimed = store.claimNext();
            if (claimed.isEmpty()) return false;
            work(claimed.get());
            return true;
        });
        return Boolean.TRUE.equals(worked);
    }

    private void work(ConformancePromotionStore.Cursor cursor) {
        UUID type = cursor.itemTypeId();
        List<Behind> batch = conformance.lockBehind(type, cursor.toRevision(), cursor.afterItemId(), batchSize);
        if (batch.isEmpty()) {
            store.finish(type);
            return;
        }
        long judgedAt = revisions.currentSchemaRevision();
        StructuralRevisions.Judge judge = revisions.judgeFor(type);
        Map<UUID, Map<UUID, Object>> values = register.committedValues(type, batch.stream().map(Behind::itemId).toList());
        Map<Integer, List<UUID>> movedTo = new HashMap<>();
        for (Behind item : batch) {
            int reached = judge.judge(item.revision(), values.getOrDefault(item.itemId(), Map.of())).revision();
            if (reached > item.revision()) movedTo.computeIfAbsent(reached, _ -> new ArrayList<>()).add(item.itemId());
        }
        movedTo.forEach((revision, items) -> conformance.promote(items, revision, judgedAt));
        int promoted = movedTo.values().stream().mapToInt(List::size).sum();
        if (promoted > 0) revisionsInUse.touched(type);
        store.advance(type, batch.getLast().itemId(), batch.size(), promoted);
        if (batch.size() < batchSize) store.finish(type);
    }

    private void announceAfterCommit() {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    events.publish(CategoryRecalculations.BACKGROUND_WORK_CHANGED, "");
                } catch (RuntimeException e) {
                    LOG.warn("Couldn't tell browsers that background work changed", e);
                }
            }
        });
    }
}
