/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.runtime.background.BackgroundTask;
import org.ntrloc.graph.runtime.background.BackgroundWorkSource;
import org.ntrloc.graph.runtime.background.BackgroundWorkStatus;
import org.ntrloc.graph.runtime.error.FailureReasons;
import org.ntrloc.graph.runtime.event.ClusterEventBroadcaster;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.ArrayList;
import java.time.OffsetDateTime;
import org.springframework.lang.Nullable;
import com.fasterxml.jackson.annotation.JsonTypeName;

/**
 * Recalculating a type's existing items in live after its pipeline changes.
 *
 * A pass is a saved cursor, worked a batch at a time by any node. A batch locks its pass (SKIP LOCKED, so nodes share
 * passes rather than wait), recalculates each item through the mutation processor in its own transaction, then moves
 * the cursor. An item's recalculation commits before the cursor moves, so a node that dies mid-batch leaves items the
 * next batch does again: harmless, since recalculating an item twice writes nothing the second time. Items changed
 * during a pass are categorized on write, as always. An item that can't be recalculated is recorded and skipped.
 */
@Service
@Order(0)
public class CategoryRecalculations implements BackgroundTask, BackgroundWorkSource {

    /** Sent to admins after a batch or a new pass commits; the Background work card reads again. */
    public static final String BACKGROUND_WORK_CHANGED = "backgroundWorkChanged";

    private static final Logger LOG = LoggerFactory.getLogger(CategoryRecalculations.class);

    private final CategoryRecalculationStore store;
    private final MutationRequestProcessor processor;
    private final InternalPrincipalResolver principals;
    private final ClusterEventBroadcaster events;
    private final TransactionTemplate batchTransaction;
    private final TransactionTemplate itemTransaction;
    private final int batchSize;

    /**
     * Creates the recalculations.
     *
     * @param store the passes' cursors
     * @param processor decides and ledgers the change
     * @param principals resolves who asked
     * @param events tells admins when work moves
     * @param transactions runs each batch in its own transaction
     * @param batchSize how many items a batch does
     */
    public CategoryRecalculations(CategoryRecalculationStore store, MutationRequestProcessor processor, InternalPrincipalResolver principals,
                                  ClusterEventBroadcaster events, PlatformTransactionManager transactions,
                                  @Value("${ntrloc.background.batch-size:50}") int batchSize) {
        this.store = store;
        this.batchSize = batchSize;
        this.processor = processor;
        this.principals = principals;
        this.events = events;
        this.batchTransaction = new TransactionTemplate(transactions);
        this.itemTransaction = new TransactionTemplate(transactions);
        this.itemTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Starts (or restarts) the type's pass, in the caller's transaction: it begins once the pipeline change commits.
     *
     * @param itemTypeId the item type
     * @param requestedBy who asked
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void start(UUID itemTypeId, UUID requestedBy) {
        store.start(itemTypeId, requestedBy);
        announceAfterCommit();
    }

    /**
     * Every pass, under way or stopped.
     *
     * @return the passes
     */
    public List<CategoryRecalculationStore.Pass> passes() {
        return store.passes();
    }

    /**
     * Every item a pass couldn't do.
     *
     * @return the failures
     */
    public List<CategoryRecalculationStore.Failure> failures() {
        return store.failures();
    }

    /**
     * A recalculation pass, under way or stopped.
     *
     * @param label what the card shows when it doesn't know the kind
     * @param scope the sandbox; null for live
     * @param startedAt when it started
     * @param progressedAt when it last moved
     * @param done how many items are done
     * @param total how many there are
     * @param itemTypeId the item type
     * @param itemTypeName its name
     * @param itemsTotal how many items it has
     * @param itemsDone how many are done
     * @param itemsLeft how many are left
     * @param itemsChanged how many changed
     * @param requestedBy who asked
     * @param stoppedReason why it stopped, if it did
     * @param failures how many items it couldn't do
     */
    @JsonTypeName("category-recalculation")
    public record WorkStatus(String label, @Nullable UUID scope, OffsetDateTime startedAt, @Nullable OffsetDateTime progressedAt,
                             Long done, Long total, UUID itemTypeId, String itemTypeName, long itemsTotal, long itemsDone,
                             long itemsLeft, long itemsChanged, @Nullable String requestedBy, @Nullable String stoppedReason,
                             long failures) implements BackgroundWorkStatus {
        static WorkStatus of(CategoryRecalculationStore.Pass p) {
            return new WorkStatus("Recalculating the categories of " + p.itemTypeName() + " items", null, p.startedAt(), p.progressedAt(),
                    p.itemsDone(), p.itemsTotal(), p.itemTypeId(), p.itemTypeName(), p.itemsTotal(), p.itemsDone(), p.itemsLeft(),
                    p.itemsChanged(), p.requestedBy(), p.stoppedReason(), p.failures());
        }
    }

    /**
     * An item a recalculation couldn't do.
     *
     * @param label what the card shows when it doesn't know the kind
     * @param scope the sandbox; null for live
     * @param startedAt always null
     * @param progressedAt always null
     * @param done always null
     * @param total always null
     * @param itemTypeId the item type
     * @param itemTypeName its name
     * @param itemId the item
     * @param reason why
     * @param failedAt when
     */
    @JsonTypeName("category-recalculation-failure")
    public record FailureStatus(String label, @Nullable UUID scope, @Nullable OffsetDateTime startedAt,
                                @Nullable OffsetDateTime progressedAt, @Nullable Long done, @Nullable Long total, UUID itemTypeId,
                                String itemTypeName, UUID itemId, String reason, OffsetDateTime failedAt) implements BackgroundWorkStatus {
        static FailureStatus of(CategoryRecalculationStore.Failure f) {
            return new FailureStatus("A " + f.itemTypeName() + " item's categories couldn't be recalculated: " + f.reason(), null, null,
                    null, null, null, f.itemTypeId(), f.itemTypeName(), f.itemId(), f.reason(), f.failedAt());
        }
    }

    @Override
    public List<BackgroundWorkStatus> backgroundWork() {
        List<BackgroundWorkStatus> work = new ArrayList<>();
        passes().forEach(p -> work.add(WorkStatus.of(p)));
        failures().forEach(f -> work.add(FailureStatus.of(f)));
        return work;
    }

    /** Works one batch of whichever pass is free; false when there was none. */
    @Override
    public boolean workOneBatch() {
        Boolean worked = batchTransaction.execute(_ -> {
            Optional<CategoryRecalculationStore.Cursor> claimed = store.claimNext();
            if (claimed.isEmpty()) return false;
            work(claimed.get());
            return true;
        });
        return Boolean.TRUE.equals(worked);
    }

    private void work(CategoryRecalculationStore.Cursor cursor) {
        UUID itemTypeId = cursor.itemTypeId();
        Optional<NtrlocPrincipal> requester = Optional.ofNullable(cursor.requestedBy()).flatMap(principals::byId);
        if (requester.isEmpty()) {
            store.stop(itemTypeId, "The admin whose change started it no longer exists");
            return;
        }
        List<UUID> items = store.itemsAfter(itemTypeId, cursor.afterItemId(), batchSize);
        if (items.isEmpty()) {
            store.finish(itemTypeId);
            return;
        }
        int changed = 0;
        for (UUID itemId : items) {
            if (recalculate(itemTypeId, itemId, requester.get())) changed++;
        }
        store.advance(itemTypeId, items.getLast(), items.size(), changed);
        if (items.size() < batchSize) store.finish(itemTypeId);
    }

    /** As the admin whose change started the pass, so the ledger and changelog say who. */
    private boolean recalculate(UUID itemTypeId, UUID itemId, NtrlocPrincipal requester) {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(requester, null, List.of()));
        SecurityContextHolder.setContext(context);
        try {
            return Boolean.TRUE.equals(itemTransaction.execute(_ -> processor.recalculateCategories(itemId, requester).isPresent()));
        } catch (RuntimeException e) {
            String reference = FailureReasons.reference();
            LOG.warn("Couldn't recalculate the categories of item {} (reference {})", itemId, reference, e);
            store.recordFailure(itemTypeId, itemId, FailureReasons.reason(e, "Its categories couldn't be recalculated.", reference));
            return false;
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    private void announceAfterCommit() {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    events.publish(BACKGROUND_WORK_CHANGED, "");
                } catch (RuntimeException e) {
                    LOG.warn("Couldn't tell browsers that background work changed", e);
                }
            }
        });
    }
}
