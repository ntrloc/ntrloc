package org.ntrloc.graph.db.coordinator;

import org.ntrloc.graph.db.partition.ledger.ItemCreateEntry;
import org.ntrloc.graph.db.partition.ledger.ItemDeleteEntry;
import org.ntrloc.graph.db.partition.ledger.ItemUpdateEntry;
import org.ntrloc.graph.db.partition.ledger.LedgerEntry;
import org.ntrloc.graph.db.partition.ledger.LedgerStoreReader;
import org.ntrloc.graph.db.partition.ledger.LedgerStoreWriter;
import org.ntrloc.graph.db.partition.ledger.LinkCreateEntry;
import org.ntrloc.graph.db.partition.ledger.LinkDeleteEntry;
import org.ntrloc.graph.db.partition.ledger.LinkEndpoint;
import org.ntrloc.graph.db.partition.ledger.LinkUpdateEntry;
import org.ntrloc.graph.db.partition.register.RegisterLinkEndpoint;
import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.ntrloc.graph.db.partition.register.RegisterStoreWriter;
import org.ntrloc.graph.db.partition.register.StagingContext;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Component
public class LedgerRegisterCoordinatorImpl implements LedgerRegisterCoordinator {

    private final LedgerStoreReader ledgerReader;
    private final LedgerStoreWriter ledgerWriter;
    private final RegisterStoreReader registerReader;
    private final RegisterStoreWriter registerWriter;
    private final ItemDeleteCascadeExpander cascadeExpander;
    private final NoOpMutationFilter noOpMutationFilter;
    private final PipelineCategoryDecisionService pipelineCategoryDecisionService;
    private final BinaryAttachmentReconciler binaryAttachmentReconciler;
    private final SchemaService schemaService;

    public LedgerRegisterCoordinatorImpl(LedgerStoreReader ledgerReader, LedgerStoreWriter ledgerWriter,
                                          RegisterStoreReader registerReader, RegisterStoreWriter registerWriter,
                                          ItemDeleteCascadeExpander cascadeExpander,
                                          NoOpMutationFilter noOpMutationFilter,
                                          PipelineCategoryDecisionService pipelineCategoryDecisionService,
                                          BinaryAttachmentReconciler binaryAttachmentReconciler,
                                          SchemaService schemaService) {
        this.ledgerReader = ledgerReader;
        this.ledgerWriter = ledgerWriter;
        this.registerReader = registerReader;
        this.registerWriter = registerWriter;
        this.cascadeExpander = cascadeExpander;
        this.noOpMutationFilter = noOpMutationFilter;
        this.pipelineCategoryDecisionService = pipelineCategoryDecisionService;
        this.binaryAttachmentReconciler = binaryAttachmentReconciler;
        this.schemaService = schemaService;
    }

    // REQUIRES_NEW on prepare/commit/abort, not the default REQUIRED: each must durably commit (or
    // roll back) as its own independent database transaction, never silently joining whatever
    // transaction happened to already be open in the caller. That's the actual defining property of
    // two-phase commit -- a prepared state has to survive on its own, confirmable or abortable by a
    // later, separate transaction -- and it was missing before: MutationRequestProcessor.process()
    // called prepare() then commit() from inside its own single @Transactional method, so both were
    // just joining that one outer transaction and a crash between them would have rolled back the
    // "already prepared" work right along with everything else. See the category decision pipeline
    // design notes for the fuller discussion of why this needed fixing.
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void prepare(List<LedgerEntry> entries, UUID transactionId, UUID actorUserId, @Nullable UUID impersonatedByUserId,
                        OffsetDateTime createdDate) {
        // No-op filtering runs first, before cascade expansion and before pipeline evaluation: a
        // mutation describes a desired state, and whatever's already true needs neither a cascade
        // nor a pipeline re-run, let alone a ledger row. See NoOpMutationFilter's own comment.
        List<LedgerEntry> expanded = cascadeExpander.expand(noOpMutationFilter.filter(entries));
        // Category decision pipelines fire here, before the ledger append below -- not in commit(),
        // after it -- so a pipeline's category decision lands in the SAME ledger row as the property
        // change that triggered it. See the category decision pipeline design notes for why this is
        // prepare()'s job, not commit()'s. commit() needs no changes to apply what this produces:
        // it already reads categoriesAdded/Removed off whatever entries it's given.
        expanded = pipelineCategoryDecisionService.enrichWithPipelineDecisions(expanded);
        ledgerWriter.append(expanded, transactionId, actorUserId, impersonatedByUserId, createdDate);

        // Items before links: link endpoint resolution needs same-transaction item staging
        // to already exist so it can prefer the fresh row over the old committed one.
        //
        // Each of properties/stateChanges/categories is a facet of ONE ItemUpdateEntry now, not a
        // separate entry type, so there's exactly one entry per item to stage here -- no grouping
        // or merging needed (that used to be a real requirement when state changes were their own
        // entry type; see git history). categories never touch staging at all -- they apply directly
        // against the already-committed row at commit time (see postItemCategoryAdd's own comment),
        // so only properties/stateChanges gate whether there's a row to stage.
        StagingContext staging = new StagingContext(transactionId, actorUserId, createdDate);
        for (LedgerEntry entry : expanded) {
            switch (entry) {
                case ItemCreateEntry e -> registerWriter.stageItemCreate(e.itemId(), e.itemTypeId(), e.properties(), e.initialStates(),
                        schemaService.binaryPropertyIdsForItemType(e.itemTypeId()), staging);
                case ItemUpdateEntry e when hasRegisterEffect(e) -> registerWriter.stageItemChange(e.itemId(), e.properties(),
                        e.stateChanges(), e.stateMachinesEnded(), binaryPropertyIdsForItem(e.itemId()), staging);
                default -> { /* handled in another phase */ }
            }
        }
        for (LedgerEntry entry : expanded) {
            switch (entry) {
                case LinkCreateEntry e -> {
                    registerWriter.stageLinkCreate(e.linkId(), e.linkTypeId(),
                            toRegisterEndpoint(e.endpointA()), toRegisterEndpoint(e.endpointB()), e.properties(), staging);
                }
                case LinkUpdateEntry e when !e.properties().isEmpty() -> registerWriter.stageLinkUpdate(e.linkId(), e.properties(), staging);
                default -> { /* handled in another phase */ }
            }
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void commit(UUID transactionId, UUID commitId) {
        List<LedgerEntry> entries = ledgerReader.readTransaction(transactionId);

        commitItems(entries, transactionId, commitId);
        commitLinks(entries, transactionId, commitId);
        // Link deletes before item deletes: a perspective row's FK to register_item has no
        // cascade, so a still-linked item can't be deleted until its links are gone first.
        deleteLinks(entries);
        deleteItems(entries);
        // Categories apply last, once the row they attach to is guaranteed to exist in its final
        // committed form (a fresh create's row, or an update's swapped-in row). Only categoryId
        // crosses into the register -- ruleId/ruleVersion/reason are attribution, a ledger-only
        // concern (the register only ever needs "is this category currently applied," never why).
        // Items only -- categories never apply to links (see LinkCreateEntry/LinkUpdateEntry's own
        // comments).
        applyCategories(entries);

        ledgerWriter.commit(transactionId, commitId);
    }

    // Binary attachments are reconciled here and in deleteItems, at commit -- never at prepare, so an
    // aborted transaction leaves the binary dynamic-property counts untouched.
    private void commitItems(List<LedgerEntry> entries, UUID transactionId, UUID commitId) {
        for (LedgerEntry entry : entries) {
            switch (entry) {
                case ItemCreateEntry e -> binaryAttachmentReconciler.reconcile(registerWriter.commitItem(e.itemId(), transactionId, commitId));
                case ItemUpdateEntry e when hasRegisterEffect(e) -> binaryAttachmentReconciler.reconcile(registerWriter.commitItem(e.itemId(), transactionId, commitId));
                default -> { /* handled in another phase */ }
            }
        }
    }

    private void commitLinks(List<LedgerEntry> entries, UUID transactionId, UUID commitId) {
        for (LedgerEntry entry : entries) {
            switch (entry) {
                case LinkCreateEntry e -> registerWriter.commitLink(e.linkId(), transactionId, commitId);
                case LinkUpdateEntry e when !e.properties().isEmpty() -> registerWriter.commitLink(e.linkId(), transactionId, commitId);
                default -> { /* handled in another phase */ }
            }
        }
    }

    private void deleteLinks(List<LedgerEntry> entries) {
        for (LedgerEntry entry : entries) {
            if (entry instanceof LinkDeleteEntry e) registerWriter.deleteLink(e.linkId());
        }
    }

    private void deleteItems(List<LedgerEntry> entries) {
        for (LedgerEntry entry : entries) {
            if (entry instanceof ItemDeleteEntry e) binaryAttachmentReconciler.reconcile(registerWriter.deleteItem(e.itemId()));
        }
    }

    private void applyCategories(List<LedgerEntry> entries) {
        for (LedgerEntry entry : entries) {
            switch (entry) {
                case ItemCreateEntry e -> e.initialCategories().forEach(m -> registerWriter.postItemCategoryAdd(e.itemId(), m.categoryId()));
                case ItemUpdateEntry e -> {
                    e.categoriesAdded().forEach(m -> registerWriter.postItemCategoryAdd(e.itemId(), m.categoryId()));
                    e.categoriesRemoved().forEach(m -> registerWriter.postItemCategoryRemove(e.itemId(), m.categoryId()));
                }
                default -> { /* handled in another phase */ }
            }
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void abort(UUID transactionId) {
        registerWriter.abort(transactionId);
        ledgerWriter.abort(transactionId);
    }

    // An ItemUpdateEntry only needs a staged/committed register row when it actually changes the
    // register: a property diff, a state change, or a state machine ending (categories apply directly
    // to the already-committed row and never gate staging).
    private static boolean hasRegisterEffect(ItemUpdateEntry e) {
        return !e.properties().isEmpty() || !e.stateChanges().isEmpty() || !e.stateMachinesEnded().isEmpty();
    }

    private Set<UUID> binaryPropertyIdsForItem(UUID itemId) {
        return schemaService.binaryPropertyIdsForItemType(registerReader.findItemTypeId(itemId).orElseThrow());
    }

    private RegisterLinkEndpoint toRegisterEndpoint(LinkEndpoint endpoint) {
        return new RegisterLinkEndpoint(endpoint.perspectiveId(), endpoint.itemId());
    }
}
