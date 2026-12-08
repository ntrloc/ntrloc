package org.ntrloc.graph.background;

import org.ntrloc.graph.db.InUse;
import org.ntrloc.graph.db.partition.register.LinkConformanceRegister;
import org.ntrloc.graph.db.partition.register.LinkConformanceRegister.Behind;
import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.ntrloc.graph.db.partition.schema.LinkRevisionsMade;
import org.ntrloc.graph.db.partition.schema.StructuralRevisions;
import org.ntrloc.graph.events.ClusterEventBroadcaster;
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

/**
 * Link promotion (docs/ntrloc-schema-evolution-plan.md step 4.2, decision 24): ConformancePromotions for links. After a
 * link type gets a new revision, its links behind it whose values already meet a later revision move up, in the link
 * conformance register only, a batch at a time from a saved cursor, each batch one transaction. Links that can't
 * move yet stay where they are; a link's own later write moves it.
 */
@Service
@Order(6)
public class LinkConformancePromotions implements BackgroundTask {

    private static final Logger LOG = LoggerFactory.getLogger(LinkConformancePromotions.class);

    private final LinkConformancePromotionStore store;
    private final LinkConformanceRegister conformance;
    private final RegisterStoreReader register;
    private final StructuralRevisions revisions;
    private final ClusterEventBroadcaster events;
    private final TransactionTemplate batchTransaction;
    private final int batchSize;
    private final InUse inUse;

    public LinkConformancePromotions(LinkConformancePromotionStore store, LinkConformanceRegister conformance, RegisterStoreReader register,
                                     StructuralRevisions revisions, ClusterEventBroadcaster events, PlatformTransactionManager transactions,
                                     @Value("${ntrloc.background.promotion-batch-size:500}") int batchSize,
                                 InUse inUse) {
        this.store = store;
        this.conformance = conformance;
        this.register = register;
        this.revisions = revisions;
        this.events = events;
        this.batchTransaction = new TransactionTemplate(transactions);
        this.batchSize = batchSize;
        this.inUse = inUse;
    }

    /** Starts a pass for each link type, in the schema change's transaction: it begins once that commits. */
    @EventListener
    void onLinkRevisionsMade(LinkRevisionsMade made) {
        made.linkTypeIds().forEach(type -> revisions.latest(type).ifPresent(latest -> store.start(type, latest.revision())));
        announceAfterCommit();
    }

    public List<LinkConformancePromotionStore.Pass> passes() {
        return store.passes();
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
        if (promoted > 0) inUse.touched(type);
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
