/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.configuration.access.pipeline.PipelineCategoryDecisionService;
import org.ntrloc.graph.inventory.item.conformance.RevisionsInUseService;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionStore.Latest;
import org.ntrloc.graph.inventory.item.ledger.BinaryLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.BinaryLinkDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.BinaryLinkUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.Conformance;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreReader;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreWriter;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkEndpoint;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkUpdateEntry;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterRecord;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterWriter;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister;
import org.ntrloc.graph.inventory.item.conformance.LinkConformanceRegister;
import org.ntrloc.graph.inventory.item.RegisterLinkEndpoint;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.inventory.item.RegisterStoreWriter;
import org.ntrloc.graph.inventory.item.StagingContext;
import org.ntrloc.graph.inventory.item.ItemBinaryLinkEvent;
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisions;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.peering.PeeringCommitObserver;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Writes the ledger and the register together: entries appended and register rows staged at prepare, both committed or
 * discarded together.
 */
@Component
public class LedgerRegisterCoordinatorImpl implements LedgerRegisterCoordinator {

    private final LedgerStoreReader ledgerReader;
    private final LedgerStoreWriter ledgerWriter;
    private final RegisterStoreReader registerReader;
    private final RegisterStoreWriter registerWriter;
    private final ItemDeleteCascadeExpander cascadeExpander;
    private final NoOpMutationFilter noOpMutationFilter;
    private final PipelineCategoryDecisionService pipelineCategoryDecisionService;
    private final SchemaService schemaService;
    private final org.ntrloc.graph.configuration.schema.revision.StructuralRevisions structuralRevisions;
    private final ItemRevisions itemRevisions;
    private final ConformanceRegister conformanceRegister;
    private final LinkRevisions linkRevisions;
    private final LinkConformanceRegister linkConformanceRegister;
    private final RevisionsInUseService revisionsInUse;
    private final ItemCardinality itemCardinality;
    private final TransactionTemplate preview;
    private final List<PeeringCommitObserver> peeringObservers;
    private final BinaryLinkRegisterWriter binaryLinks;
    private final BinaryLinkRegisterReader binaryLinkReader;
    private final ApplicationEventPublisher events;

    /**
     * Creates the coordinator.
     *
     * @param ledgerReader reads the ledger
     * @param ledgerWriter writes it
     * @param registerReader reads the register
     * @param registerWriter writes it
     * @param cascadeExpander adds the deletes an item's delete brings
     * @param noOpMutationFilter drops entries that change nothing
     * @param pipelineCategoryDecisionService decides categories
     * @param schemaService reads the schema
     * @param structuralRevisions structural revisions
     * @param itemRevisions judges item writes
     * @param conformanceRegister items' conformance
     * @param linkRevisions judges link writes
     * @param linkConformanceRegister links' conformance
     * @param itemCardinality judges link counts
     * @param revisionsInUse told when items or links move
     * @param transactions runs the savepoint a preview rolls back
     * @param peeringObservers told of each commit
     * @param binaryLinks writes item–binary links
     * @param binaryLinkReader reads them
     * @param events publishes binary link events
     */
    public LedgerRegisterCoordinatorImpl(LedgerStoreReader ledgerReader, LedgerStoreWriter ledgerWriter,
                                          RegisterStoreReader registerReader, RegisterStoreWriter registerWriter,
                                          ItemDeleteCascadeExpander cascadeExpander,
                                          NoOpMutationFilter noOpMutationFilter,
                                          PipelineCategoryDecisionService pipelineCategoryDecisionService,
                                          SchemaService schemaService,
                                          org.ntrloc.graph.configuration.schema.revision.StructuralRevisions structuralRevisions,
                                          ItemRevisions itemRevisions, ConformanceRegister conformanceRegister,
                                          LinkRevisions linkRevisions, LinkConformanceRegister linkConformanceRegister,
                                          ItemCardinality itemCardinality, RevisionsInUseService revisionsInUse, PlatformTransactionManager transactions,
                                          List<PeeringCommitObserver> peeringObservers, BinaryLinkRegisterWriter binaryLinks,
                                          BinaryLinkRegisterReader binaryLinkReader, ApplicationEventPublisher events) {
        this.ledgerReader = ledgerReader;
        this.ledgerWriter = ledgerWriter;
        this.registerReader = registerReader;
        this.registerWriter = registerWriter;
        this.cascadeExpander = cascadeExpander;
        this.noOpMutationFilter = noOpMutationFilter;
        this.pipelineCategoryDecisionService = pipelineCategoryDecisionService;
        this.schemaService = schemaService;
        this.structuralRevisions = structuralRevisions;
        this.itemRevisions = itemRevisions;
        this.conformanceRegister = conformanceRegister;
        this.linkRevisions = linkRevisions;
        this.linkConformanceRegister = linkConformanceRegister;
        this.itemCardinality = itemCardinality;
        this.revisionsInUse = revisionsInUse;
        this.preview = new TransactionTemplate(transactions);
        this.preview.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        // Empty unless a peering implementation is installed (org.ntrloc.graph.peering).
        this.peeringObservers = List.copyOf(peeringObservers);
        this.binaryLinks = binaryLinks;
        this.binaryLinkReader = binaryLinkReader;
        this.events = events;
    }

    /**
     * Each create and property write carries its conclusion about the item's or link's revision: a create at its type's
     * latest; a write at the latest revision its result fully conforms to.
     */
    private List<LedgerEntry> withConformance(List<LedgerEntry> entries) {
        long judgedAt = structuralRevisions.currentSchemaRevision();
        Map<UUID, Integer> latest = new HashMap<>();
        return entries.stream().map(entry -> switch (entry) {
            case ItemCreateEntry e when e.conformance() == null -> e.withConformance(new Conformance(latest.computeIfAbsent(e.itemTypeId(),
                    type -> structuralRevisions.latest(type).map(Latest::revision).orElse(1)), judgedAt));
            case ItemUpdateEntry e when e.conformance() == null && !e.properties().isEmpty() ->
                    e.withConformance(itemRevisions.conclude(e.itemId(), e.properties()));
            case ItemLinkCreateEntry e when e.conformance() == null -> e.withConformance(new Conformance(latest.computeIfAbsent(e.linkTypeId(),
                    type -> structuralRevisions.latest(type).map(Latest::revision).orElse(1)), judgedAt));
            case ItemLinkUpdateEntry e when e.conformance() == null && !e.properties().isEmpty() ->
                    e.withConformance(linkRevisions.conclude(e.linkId(), e.properties()));
            default -> entry;
        }).toList();
    }

    /**
     * A conclusion judged against an older schema revision than the one already in the conformance register (a
     * promotion ran meanwhile) is judged again, from the write's own conclusion, against the values as now committed. A
     * write moving the item to another revision can change the revisions in use (RevisionsInUseService).
     */
    private void postConformance(UUID itemId, UUID itemTypeId, Conformance concluded) {
        Optional<Conformance> current = conformanceRegister.lock(itemId);
        Conformance posted = current
                .filter(c -> c.judgedAt() > concluded.judgedAt())
                .map(_ -> new Conformance(itemRevisions.judge(itemId, concluded.revision(), Map.of()).revision(),
                        structuralRevisions.currentSchemaRevision()))
                .orElse(concluded);
        conformanceRegister.put(itemId, itemTypeId, posted);
        if (current.isPresent() && current.get().revision() != posted.revision()) revisionsInUse.touched(itemTypeId);
    }

    /** As postConformance, for a link. */
    private void postLinkConformance(UUID linkId, UUID linkTypeId, Conformance concluded) {
        Optional<Conformance> current = linkConformanceRegister.lock(linkId);
        Conformance posted = current
                .filter(c -> c.judgedAt() > concluded.judgedAt())
                .map(_ -> new Conformance(linkRevisions.judge(linkId, concluded.revision(), Map.of()).revision(),
                        structuralRevisions.currentSchemaRevision()))
                .orElse(concluded);
        linkConformanceRegister.put(linkId, linkTypeId, posted);
        if (current.isPresent() && current.get().revision() != posted.revision()) revisionsInUse.touched(linkTypeId);
    }

    /** REQUIRES_NEW: a prepared state must survive on its own, to be committed or aborted by a later transaction. */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void prepare(List<LedgerEntry> entries, UUID transactionId, UUID actorUserId, @Nullable UUID impersonatedByUserId,
                        OffsetDateTime createdDate) {
        // No-op filtering runs first, before cascade expansion and before pipeline evaluation: a
        // mutation describes a desired state, and whatever's already true needs neither a cascade
        // nor a pipeline re-run, let alone a ledger row. See NoOpMutationFilter's own comment.
        List<LedgerEntry> expanded = cascadeExpander.expand(noOpMutationFilter.filter(entries));
        // Items before links: link endpoint resolution needs same-transaction item staging to already exist so it
        // can prefer the fresh row over the old committed one. Categories never touch staging (commit() applies them
        // from the entries), so staging comes first and the pipelines decide against it.
        stage(expanded, new StagingContext(transactionId, actorUserId, createdDate));
        // Category decision pipelines decide here, before the ledger append, so a decision lands in the same ledger row
        // as the change that triggered it.
        expanded = decideCategories(expanded, transactionId, true);
        expanded = withConformance(expanded);
        ledgerWriter.append(expanded, transactionId, actorUserId, impersonatedByUserId, createdDate);
    }

    @Override
    public List<LedgerEntry> previewCategories(List<LedgerEntry> entries, UUID actorUserId, OffsetDateTime createdDate, boolean includeReached) {
        return preview.execute(status -> {
            UUID transactionId = UUID.randomUUID();
            List<LedgerEntry> expanded = cascadeExpander.expand(noOpMutationFilter.filter(entries));
            stage(expanded, new StagingContext(transactionId, actorUserId, createdDate));
            List<LedgerEntry> decided = decideCategories(expanded, transactionId, includeReached);
            status.setRollbackOnly();
            return decided;
        });
    }

    /**
     * The pipelines decide against the register as it will be once this transaction commits: in a savepoint, the
     * register part of commit()'s flip runs, the pipelines read the result with ordinary reads, and it's rolled back.
     * Nothing outside the register runs (conformance, in-use, binary attachments, link counts are commit()'s).
     */
    private List<LedgerEntry> decideCategories(List<LedgerEntry> entries, UUID transactionId, boolean includeReached) {
        return preview.execute(status -> {
            // Before the flip: a removed link's ends are read while it's still there.
            List<RegisterLinkEndpoint> linkEnds = includeReached ? pipelineCategoryDecisionService.linkEnds(entries) : null;
            UUID previewCommitId = UUID.randomUUID();
            for (LedgerEntry entry : entries) {
                switch (entry) {
                    case ItemCreateEntry e -> registerWriter.commitItem(e.itemId(), transactionId, previewCommitId);
                    case ItemUpdateEntry e when hasRegisterEffect(e) -> registerWriter.commitItem(e.itemId(), transactionId, previewCommitId);
                    default -> { /* links and deletes below */ }
                }
            }
            for (LedgerEntry entry : entries) {
                switch (entry) {
                    case ItemLinkCreateEntry e -> registerWriter.commitLink(e.linkId(), transactionId, previewCommitId);
                    case ItemLinkUpdateEntry e when !e.properties().isEmpty() -> registerWriter.commitLink(e.linkId(), transactionId, previewCommitId);
                    default -> { /* items above, deletes below */ }
                }
            }
            entries.stream().filter(ItemLinkDeleteEntry.class::isInstance).map(ItemLinkDeleteEntry.class::cast).forEach(e -> registerWriter.deleteLink(e.linkId()));
            entries.stream().filter(BinaryLinkDeleteEntry.class::isInstance).map(BinaryLinkDeleteEntry.class::cast).forEach(e -> binaryLinks.delete(e.linkId()));
            entries.stream().filter(ItemDeleteEntry.class::isInstance).map(ItemDeleteEntry.class::cast).forEach(e -> registerWriter.deleteItem(e.itemId()));
            List<LedgerEntry> decided = pipelineCategoryDecisionService.enrichWithPipelineDecisions(entries, linkEnds);
            status.setRollbackOnly();
            return decided;
        });
    }

    private void stage(List<LedgerEntry> expanded, StagingContext staging) {
        for (LedgerEntry entry : expanded) {
            switch (entry) {
                case ItemCreateEntry e -> registerWriter.stageItemCreate(e.itemId(), e.itemTypeId(), e.properties(), e.initialStates(), staging);
                case ItemUpdateEntry e when hasRegisterEffect(e) -> registerWriter.stageItemChange(e.itemId(), e.properties(),
                        e.stateChanges(), e.stateMachinesEnded(), staging);
                default -> { /* handled in another phase */ }
            }
        }
        for (LedgerEntry entry : expanded) {
            switch (entry) {
                case ItemLinkCreateEntry e -> {
                    registerWriter.stageLinkCreate(e.linkId(), e.linkTypeId(),
                            toRegisterEndpoint(e.endpointA()), toRegisterEndpoint(e.endpointB()), e.properties(), staging);
                }
                case ItemLinkUpdateEntry e when !e.properties().isEmpty() -> registerWriter.stageLinkUpdate(e.linkId(), e.properties(), staging);
                case BinaryLinkCreateEntry e -> binaryLinks.stageCreate(e.linkId(), e.linkTypeId(), e.perspectiveId(), e.itemId(), e.binaryId(),
                        e.properties(), staging);
                case BinaryLinkUpdateEntry e when !e.properties().isEmpty() -> binaryLinks.stageUpdate(e.linkId(), e.properties(), staging);
                default -> { /* handled in another phase */ }
            }
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void commit(UUID transactionId, UUID commitId) {
        List<LedgerEntry> entries = ledgerReader.readTransaction(transactionId);

        ItemCardinality.Changed countsChanged = linkCountsChanged(entries);
        List<ItemBinaryLinkEvent> detached = detached(entries);
        commitItems(entries, transactionId, commitId);
        commitLinks(entries, transactionId, commitId);
        // Link deletes before item deletes: a perspective row's FK to register_item has no
        // cascade, so a still-linked item can't be deleted until its links are gone first. The same goes for binary links.
        deleteLinks(entries);
        deleteItems(entries);
        itemCardinality.post(countsChanged);
        // Categories last, once their item's row is final; only which categories apply reaches the register.
        applyCategories(entries);

        ledgerWriter.commit(transactionId, commitId);

        // Peering, last: observers see the change as committed, and whatever they write (an outbox row) is in this
        // same transaction, so it commits or rolls back with the change. Proxies never pass through here (they're
        // the journal's, JournalRegisterCoordinator), so observers only ever hear of this domain's own changes.
        peeringObservers.forEach(observer -> observer.committed(transactionId, commitId, entries));
        attached(entries).forEach(events::publishEvent);
        detached.forEach(events::publishEvent);
    }

    /**
     * Deleted for each item–binary link the transaction deletes (ItemBinaryLinkEvent), read while it and its item are
     * there.
     */
    private List<ItemBinaryLinkEvent> detached(List<LedgerEntry> entries) {
        List<BinaryLinkRegisterRecord> links = entries.stream().filter(BinaryLinkDeleteEntry.class::isInstance)
                .map(e -> ((BinaryLinkDeleteEntry) e).linkId()).map(binaryLinkReader::find).flatMap(Optional::stream).toList();
        if (links.isEmpty()) return List.of();
        Map<UUID, UUID> typeOf = registerReader.itemTypeIds(links.stream().map(BinaryLinkRegisterRecord::itemId).collect(Collectors.toSet()));
        return links.stream().<ItemBinaryLinkEvent>map(l -> new ItemBinaryLinkEvent.Deleted(l.itemId(), typeOf.get(l.itemId()),
                l.perspectiveId(), l.linkId(), l.binaryId())).toList();
    }

    /** Created for each item–binary link the transaction committed (ItemBinaryLinkEvent). */
    private List<ItemBinaryLinkEvent> attached(List<LedgerEntry> entries) {
        List<BinaryLinkCreateEntry> created = entries.stream().filter(BinaryLinkCreateEntry.class::isInstance)
                .map(BinaryLinkCreateEntry.class::cast).toList();
        if (created.isEmpty()) return List.of();
        Map<UUID, UUID> typeOf = registerReader.itemTypeIds(created.stream().map(BinaryLinkCreateEntry::itemId).collect(Collectors.toSet()));
        // An item deleted in the same transaction took its new link with it: nothing was attached.
        return created.stream().filter(e -> typeOf.containsKey(e.itemId()))
                .<ItemBinaryLinkEvent>map(e -> new ItemBinaryLinkEvent.Created(e.itemId(), typeOf.get(e.itemId()),
                        e.perspectiveId(), e.linkId(), e.binaryId())).toList();
    }

    private void commitItems(List<LedgerEntry> entries, UUID transactionId, UUID commitId) {
        for (LedgerEntry entry : entries) {
            switch (entry) {
                case ItemCreateEntry e -> {
                    registerWriter.commitItem(e.itemId(), transactionId, commitId);
                    if (e.conformance() != null) postConformance(e.itemId(), e.itemTypeId(), e.conformance());
                }
                case ItemUpdateEntry e when hasRegisterEffect(e) -> {
                    registerWriter.commitItem(e.itemId(), transactionId, commitId);
                    if (e.conformance() != null) postConformance(e.itemId(), registerReader.findItemTypeId(e.itemId()).orElseThrow(), e.conformance());
                }
                default -> { /* handled in another phase */ }
            }
        }
    }

    private void commitLinks(List<LedgerEntry> entries, UUID transactionId, UUID commitId) {
        for (LedgerEntry entry : entries) {
            switch (entry) {
                case ItemLinkCreateEntry e -> {
                    registerWriter.commitLink(e.linkId(), transactionId, commitId);
                    if (e.conformance() != null) postLinkConformance(e.linkId(), e.linkTypeId(), e.conformance());
                }
                case ItemLinkUpdateEntry e when !e.properties().isEmpty() -> {
                    registerWriter.commitLink(e.linkId(), transactionId, commitId);
                    if (e.conformance() != null) postLinkConformance(e.linkId(), registerReader.findLinkTypeId(e.linkId()).orElseThrow(), e.conformance());
                }
                case BinaryLinkCreateEntry e -> binaryLinks.commit(e.linkId(), transactionId, commitId);
                case BinaryLinkUpdateEntry e when !e.properties().isEmpty() -> binaryLinks.commit(e.linkId(), transactionId, commitId);
                default -> { /* handled in another phase */ }
            }
        }
    }

    /**
     * The perspectives whose link counts the transaction sets, per item that outlives it: both ends of each link
     * created or deleted (read before the deletes, while the link is there), and a new item's other perspectives, with
     * none.
     */
    private ItemCardinality.Changed linkCountsChanged(List<LedgerEntry> entries) {
        Map<UUID, Set<UUID>> changed = new HashMap<>();
        Map<UUID, Set<UUID>> unlinked = new HashMap<>();
        Set<UUID> deletedItems = new HashSet<>();
        for (LedgerEntry entry : entries) {
            switch (entry) {
                case ItemCreateEntry e -> unlinked.put(e.itemId(),
                        new HashSet<>(CardinalityRevisions.perspectivesOf(schemaService.getAdminSchema(), e.itemTypeId())));
                case ItemLinkCreateEntry e -> {
                    changed.computeIfAbsent(e.endpointA().itemId(), _ -> new HashSet<>()).add(e.endpointA().perspectiveId());
                    changed.computeIfAbsent(e.endpointB().itemId(), _ -> new HashSet<>()).add(e.endpointB().perspectiveId());
                }
                case ItemLinkDeleteEntry e -> registerReader.findLinkEndpoints(e.linkId()).forEach(end ->
                        changed.computeIfAbsent(end.itemId(), _ -> new HashSet<>()).add(end.perspectiveId()));
                case ItemDeleteEntry e -> deletedItems.add(e.itemId());
                default -> { /* no link count changes */ }
            }
        }
        deletedItems.forEach(changed::remove);
        deletedItems.forEach(unlinked::remove);
        unlinked.forEach((item, perspectives) -> perspectives.removeAll(changed.getOrDefault(item, Set.of())));
        return new ItemCardinality.Changed(changed, unlinked);
    }

    private void deleteLinks(List<LedgerEntry> entries) {
        for (LedgerEntry entry : entries) {
            if (entry instanceof ItemLinkDeleteEntry e) {
                registerWriter.deleteLink(e.linkId());
                linkConformanceRegister.delete(e.linkId()).ifPresent(revisionsInUse::touched);
            }
            if (entry instanceof BinaryLinkDeleteEntry e) binaryLinks.delete(e.linkId());
        }
    }

    private void deleteItems(List<LedgerEntry> entries) {
        for (LedgerEntry entry : entries) {
            if (entry instanceof ItemDeleteEntry e) {
                registerWriter.deleteItem(e.itemId());
                conformanceRegister.delete(e.itemId()).ifPresent(revisionsInUse::touched);
            }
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
        binaryLinks.abort(transactionId);
        registerWriter.abort(transactionId);
        ledgerWriter.abort(transactionId);
    }

    /**
     * An ItemUpdateEntry only needs a staged/committed register row when it actually changes the register: a property
     * diff, a state change, or a state machine ending (categories apply directly to the already-committed row and never
     * gate staging).
     */
    private static boolean hasRegisterEffect(ItemUpdateEntry e) {
        return !e.properties().isEmpty() || !e.stateChanges().isEmpty() || !e.stateMachinesEnded().isEmpty();
    }

    private RegisterLinkEndpoint toRegisterEndpoint(ItemLinkEndpoint endpoint) {
        return new RegisterLinkEndpoint(endpoint.perspectiveId(), endpoint.itemId());
    }
}
