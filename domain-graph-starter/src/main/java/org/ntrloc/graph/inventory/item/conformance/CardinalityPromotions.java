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
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisions;
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisionsMade;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions;
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisionStore.Revision;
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
 * Cardinality promotion: ConformancePromotions for a perspective's link counts. After a perspective gets a new
 * cardinality revision, the items behind it whose link count already meets a later revision move up, in the conformance
 * register only, a batch at a time from a saved cursor, each batch one transaction. Items that can't move yet stay
 * where they are; their own link writes move them.
 */
@Service
@Order(7)
public class CardinalityPromotions implements BackgroundTask, BackgroundWorkSource {

    private static final Logger LOG = LoggerFactory.getLogger(CardinalityPromotions.class);

    private final CardinalityPromotionStore store;
    private final ConformanceRegister conformance;
    private final RegisterStoreReader register;
    private final CardinalityRevisions revisions;
    private final StructuralRevisions structuralRevisions;
    private final SchemaService schemaService;
    private final ClusterEventBroadcaster events;
    private final TransactionTemplate batchTransaction;
    private final int batchSize;

    /**
     * Creates the promotions.
     *
     * @param store the passes' cursors
     * @param conformance the items' conformance
     * @param register reads links
     * @param revisions cardinality revisions
     * @param structuralRevisions structural revisions
     * @param schemaService reads the schema
     * @param events tells admins when work moves
     * @param transactions runs each batch in its own transaction
     * @param batchSize how many items a batch checks
     */
    public CardinalityPromotions(CardinalityPromotionStore store, ConformanceRegister conformance, RegisterStoreReader register,
                                 CardinalityRevisions revisions, StructuralRevisions structuralRevisions, SchemaService schemaService,
                                 ClusterEventBroadcaster events, PlatformTransactionManager transactions,
                                 @Value("${ntrloc.background.promotion-batch-size:500}") int batchSize) {
        this.store = store;
        this.conformance = conformance;
        this.register = register;
        this.revisions = revisions;
        this.structuralRevisions = structuralRevisions;
        this.schemaService = schemaService;
        this.events = events;
        this.batchTransaction = new TransactionTemplate(transactions);
        this.batchSize = batchSize;
    }

    /** Starts a pass for each perspective, in the schema change's transaction: it begins once that commits. */
    @EventListener
    void onCardinalityRevisionsMade(CardinalityRevisionsMade made) {
        made.itemTypesByPerspective().forEach((perspective, types) -> revisions.latest(perspective).ifPresent(latest ->
                store.start(perspective, latest.revision(), conformance.countBehindOn(perspective, types, latest.revision()))));
        announceAfterCommit();
    }

    /**
     * Every pass under way.
     *
     * @return the passes
     */
    public List<CardinalityPromotionStore.Pass> passes() {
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
     * @param perspectiveId the perspective
     * @param perspectiveName its name
     * @param toRevision the cardinality revision items are moved to
     * @param itemsChecked how many have been checked
     * @param itemsLeft how many are left
     * @param itemsPromoted how many have been moved
     */
    @JsonTypeName("cardinality-promotion")
    public record WorkStatus(String label, @Nullable UUID scope, OffsetDateTime startedAt, @Nullable OffsetDateTime progressedAt,
                             Long done, Long total, UUID perspectiveId, String perspectiveName, int toRevision, long itemsChecked,
                             long itemsLeft, long itemsPromoted) implements BackgroundWorkStatus {
        static WorkStatus of(CardinalityPromotionStore.Pass p) {
            return new WorkStatus("Moving items to revision " + p.toRevision() + " of " + p.perspectiveName(), null, p.startedAt(), p.progressedAt(), p.itemsChecked(),
                    p.itemsChecked() + p.itemsLeft(), p.perspectiveId(), p.perspectiveName(), p.toRevision(), p.itemsChecked(), p.itemsLeft(), p.itemsPromoted());
        }
    }

    @Override
    public List<BackgroundWorkStatus> backgroundWork() {
        return passes().stream().<BackgroundWorkStatus>map(WorkStatus::of).toList();
    }

    @Override
    public boolean workOneBatch() {
        Boolean worked = batchTransaction.execute(_ -> {
            Optional<CardinalityPromotionStore.Cursor> claimed = store.claimNext();
            if (claimed.isEmpty()) return false;
            work(claimed.get());
            return true;
        });
        return Boolean.TRUE.equals(worked);
    }

    private void work(CardinalityPromotionStore.Cursor cursor) {
        UUID perspective = cursor.perspectiveId();
        List<UUID> types = CardinalityRevisions.itemTypesWith(schemaService.getAdminSchema(), perspective);
        List<Behind> batch = types.isEmpty() ? List.of()
                : conformance.lockBehindOn(perspective, types, cursor.toRevision(), cursor.afterItemId(), batchSize);
        if (batch.isEmpty()) {
            store.finish(perspective);
            return;
        }
        long judgedAt = structuralRevisions.currentSchemaRevision();
        List<Revision> all = revisions.from(perspective, 1);
        Map<UUID, Integer> counts = register.countLinksForPerspective(batch.stream().map(Behind::itemId).toList(), perspective);
        Map<Integer, List<UUID>> movedTo = new HashMap<>();
        for (Behind item : batch) {
            CardinalityRevisions.newestMet(all, item.revision(), counts.getOrDefault(item.itemId(), 0))
                    .filter(reached -> reached > item.revision())
                    .ifPresent(reached -> movedTo.computeIfAbsent(reached, _ -> new ArrayList<>()).add(item.itemId()));
        }
        movedTo.forEach((revision, items) -> conformance.promoteOn(perspective, items, revision, judgedAt));
        int promoted = movedTo.values().stream().mapToInt(List::size).sum();
        store.advance(perspective, batch.getLast().itemId(), batch.size(), promoted);
        if (batch.size() < batchSize) store.finish(perspective);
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
