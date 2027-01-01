/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.ntrloc.graph.configuration.access.category.CategoryRecalculations;
import org.ntrloc.graph.runtime.background.BackgroundTask;
import org.ntrloc.graph.runtime.background.BackgroundWorkSource;
import org.ntrloc.graph.runtime.background.BackgroundWorkStatus;
import org.ntrloc.graph.inventory.item.conformance.LinkConformanceRegister.Behind;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.revision.LinkRevisionsMade;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions;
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
 * Link promotion: ConformancePromotions for links. After a link type gets a new revision, its links behind it whose
 * values already meet a later revision move up, in the link conformance register only, a batch at a time from a saved
 * cursor, each batch one transaction. Links that can't move yet stay where they are; a link's own later write moves it.
 */
@Service
@Order(6)
public class LinkConformancePromotions implements BackgroundTask, BackgroundWorkSource {

    private static final Logger LOG = LoggerFactory.getLogger(LinkConformancePromotions.class);

    private final LinkConformancePromotionStore store;
    private final LinkConformanceRegister conformance;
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
     * @param conformance the links' conformance
     * @param register reads links' values
     * @param revisions structural revisions
     * @param events tells admins when work moves
     * @param transactions runs each batch in its own transaction
     * @param batchSize how many links a batch checks
     * @param revisionsInUse told when links move
     */
    public LinkConformancePromotions(LinkConformancePromotionStore store, LinkConformanceRegister conformance, RegisterStoreReader register,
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

    /** Starts a pass for each link type, in the schema change's transaction: it begins once that commits. */
    @EventListener
    void onLinkRevisionsMade(LinkRevisionsMade made) {
        made.linkTypeIds().forEach(type -> revisions.latest(type).ifPresent(latest -> store.start(type, latest.revision())));
        announceAfterCommit();
    }

    /**
     * Every pass under way.
     *
     * @return the passes
     */
    public List<LinkConformancePromotionStore.Pass> passes() {
        return store.passes();
    }

    /**
     * A pass moving links up to a revision.
     *
     * @param label what the card shows when it doesn't know the kind
     * @param scope the sandbox; null for live
     * @param startedAt when the pass started
     * @param progressedAt when it last moved
     * @param done how many links have been checked
     * @param total how many links there are to check
     * @param linkTypeId the link type
     * @param linkTypeName its name
     * @param toRevision the revision links are moved to
     * @param linksChecked how many have been checked
     * @param linksLeft how many are left
     * @param linksPromoted how many have been moved
     */
    @JsonTypeName("link-conformance-promotion")
    public record WorkStatus(String label, @Nullable UUID scope, OffsetDateTime startedAt, @Nullable OffsetDateTime progressedAt,
                             Long done, Long total, UUID linkTypeId, String linkTypeName, int toRevision, long linksChecked,
                             long linksLeft, long linksPromoted) implements BackgroundWorkStatus {
        static WorkStatus of(LinkConformancePromotionStore.Pass p) {
            return new WorkStatus("Moving " + p.linkTypeName() + " links to revision " + p.toRevision(), null, p.startedAt(), p.progressedAt(), p.linksChecked(),
                    p.linksChecked() + p.linksLeft(), p.linkTypeId(), p.linkTypeName(), p.toRevision(), p.linksChecked(), p.linksLeft(), p.linksPromoted());
        }
    }

    @Override
    public List<BackgroundWorkStatus> backgroundWork() {
        return passes().stream().<BackgroundWorkStatus>map(WorkStatus::of).toList();
    }

    @Override
    public boolean workOneBatch() {
        Boolean worked = batchTransaction.execute(_ -> {
            Optional<LinkConformancePromotionStore.Cursor> claimed = store.claimNext();
            if (claimed.isEmpty()) return false;
            work(claimed.get());
            return true;
        });
        return Boolean.TRUE.equals(worked);
    }

    private void work(LinkConformancePromotionStore.Cursor cursor) {
        UUID type = cursor.linkTypeId();
        List<Behind> batch = conformance.lockBehind(type, cursor.toRevision(), cursor.afterLinkId(), batchSize);
        if (batch.isEmpty()) {
            store.finish(type);
            return;
        }
        long judgedAt = revisions.currentSchemaRevision();
        StructuralRevisions.Judge judge = revisions.judgeFor(type);
        Map<UUID, Map<UUID, Object>> values = register.committedLinkValues(type, batch.stream().map(Behind::linkId).toList());
        Map<Integer, List<UUID>> movedTo = new HashMap<>();
        for (Behind link : batch) {
            int reached = judge.judge(link.revision(), values.getOrDefault(link.linkId(), Map.of())).revision();
            if (reached > link.revision()) movedTo.computeIfAbsent(reached, _ -> new ArrayList<>()).add(link.linkId());
        }
        movedTo.forEach((revision, links) -> conformance.promote(links, revision, judgedAt));
        int promoted = movedTo.values().stream().mapToInt(List::size).sum();
        if (promoted > 0) revisionsInUse.touched(type);
        store.advance(type, batch.getLast().linkId(), batch.size(), promoted);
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
