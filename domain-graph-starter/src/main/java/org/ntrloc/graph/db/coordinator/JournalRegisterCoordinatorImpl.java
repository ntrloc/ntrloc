package org.ntrloc.graph.db.coordinator;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.db.InUse;
import org.ntrloc.graph.db.partition.journal.JournalStoreWriter;
import org.ntrloc.graph.db.partition.journal.ProxyReceived;
import org.ntrloc.graph.db.partition.journal.ProxyReclaimed;
import org.ntrloc.graph.db.partition.schema.definition.mutation.DeleteItemDefinitionMutation;
import org.ntrloc.graph.db.partition.journal.JournalEntry;
import org.ntrloc.graph.db.partition.journal.ProxyReleased;
import org.ntrloc.graph.db.partition.journal.ProxyUpdated;
import org.ntrloc.graph.db.partition.ledger.Conformance;
import org.ntrloc.graph.db.partition.register.ConformanceRegister;
import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.ntrloc.graph.db.partition.register.RegisterStoreWriter;
import org.ntrloc.graph.db.partition.register.StagingContext;
import org.ntrloc.graph.db.partition.schema.CardinalityRevisions;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.StructuralRevisions;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.repository.StructuralRevisionStore.Latest;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.LentKind;
import org.ntrloc.graph.peering.PeeringOriginWriter;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

// Stages and commits each register change in the one transaction (the register's own staging is how a row is
// written; there's no prepared state to keep here). Conformance and link counts are posted as the ledger side posts
// them for a local item, so a proxy reads like any other item.
@Component
public class JournalRegisterCoordinatorImpl implements JournalRegisterCoordinator {

    private final JournalStoreWriter journalWriter;
    private final RegisterStoreReader registerReader;
    private final RegisterStoreWriter registerWriter;
    private final PeeringOrigins origins;
    private final PeeringOriginWriter originWriter;
    private final SchemaService schemaService;
    private final StructuralRevisions structuralRevisions;
    private final ItemRevisions itemRevisions;
    private final ConformanceRegister conformanceRegister;
    private final ItemCardinality itemCardinality;
    private final BinaryAttachmentReconciler binaryAttachmentReconciler;
    private final InUse inUse;

    public JournalRegisterCoordinatorImpl(JournalStoreWriter journalWriter, RegisterStoreReader registerReader,
                                          RegisterStoreWriter registerWriter, PeeringOrigins origins, PeeringOriginWriter originWriter,
                                          SchemaService schemaService, StructuralRevisions structuralRevisions, ItemRevisions itemRevisions,
                                          ConformanceRegister conformanceRegister, ItemCardinality itemCardinality,
                                          BinaryAttachmentReconciler binaryAttachmentReconciler, InUse inUse) {
        this.journalWriter = journalWriter;
        this.registerReader = registerReader;
        this.registerWriter = registerWriter;
        this.origins = origins;
        this.originWriter = originWriter;
        this.schemaService = schemaService;
        this.structuralRevisions = structuralRevisions;
        this.itemRevisions = itemRevisions;
        this.conformanceRegister = conformanceRegister;
        this.itemCardinality = itemCardinality;
        this.binaryAttachmentReconciler = binaryAttachmentReconciler;
        this.inUse = inUse;
    }

    // One transaction: SchemaService.applyMutations joins it, so the type and its origin mapping commit together (a
    // lent type is never left looking local). Its cache is rebuilt as applyMutations returns, before this commits.
    @Override
    @Transactional
    public UUID receiveType(ForeignOrigin typeOrigin, CreateItemDefinitionMutation definition, LentKind kind) {
        schemaService.applyMutations(List.of(definition));
        UUID itemTypeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(definition.name()))
                .findFirst().orElseThrow().id();
        originWriter.recordTypeOrigin(itemTypeId, typeOrigin, kind);
        return itemTypeId;
    }

    @Override
    @Transactional
    public UUID receiveTypeAgain(ForeignOrigin typeOrigin, CreateItemDefinitionMutation definition, LentKind kind) {
        schemaService.applyMutations(List.of(definition));
        UUID itemTypeId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(definition.name()))
                .findFirst().orElseThrow().id();
        originWriter.remapTypeOrigin(typeOrigin, itemTypeId, kind);
        return itemTypeId;
    }

    @Override
    @Transactional
    public void changeKind(UUID itemTypeId, LentKind kind) {
        originWriter.setTypeKind(itemTypeId, kind);
    }

    @Override
    @Transactional
    public UUID receive(ProxyReceived entry, UUID receivedBy) {
        UUID itemId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        UUID itemTypeId = entry.itemTypeId();

        registerWriter.stageItemCreate(itemId, itemTypeId, entry.properties(), Map.of(),
                schemaService.binaryPropertyIdsForItemType(itemTypeId), new StagingContext(transactionId, receivedBy, now));
        binaryAttachmentReconciler.reconcile(registerWriter.commitItem(itemId, transactionId, UUID.randomUUID()));
        // Created at its type's latest revision, as a local create is (LedgerRegisterCoordinatorImpl.withConformance).
        int revision = structuralRevisions.latest(itemTypeId).map(Latest::revision).orElse(1);
        conformanceRegister.put(itemId, itemTypeId, new Conformance(revision, structuralRevisions.currentSchemaRevision()));
        // A new item, linked by nothing yet.
        Set<UUID> perspectives = new HashSet<>(CardinalityRevisions.perspectivesOf(schemaService.getAdminSchema(), itemTypeId));
        itemCardinality.post(new ItemCardinality.Changed(Map.of(), Map.of(itemId, perspectives)));

        originWriter.recordItemOrigin(itemId, entry.origin());
        journalWriter.append(entry, itemId, receivedBy, now);
        return itemId;
    }

    @Override
    @Transactional
    public void update(ProxyUpdated entry, UUID receivedBy) {
        UUID itemId = proxyFor(entry.origin());
        UUID itemTypeId = registerReader.findItemTypeId(itemId).orElseThrow();
        UUID transactionId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        if (!entry.properties().isEmpty()) {
            Conformance concluded = itemRevisions.conclude(itemId, entry.properties());
            registerWriter.stageItemChange(itemId, entry.properties(), Map.of(), Set.of(),
                    schemaService.binaryPropertyIdsForItemType(itemTypeId), new StagingContext(transactionId, receivedBy, now));
            binaryAttachmentReconciler.reconcile(registerWriter.commitItem(itemId, transactionId, UUID.randomUUID()));
            Integer before = conformanceRegister.lock(itemId).map(Conformance::revision).orElse(null);
            conformanceRegister.put(itemId, itemTypeId, concluded);
            if (before != null && before != concluded.revision()) inUse.touched(itemTypeId);
        }
        journalWriter.append(entry, itemId, receivedBy, now);
    }

    @Override
    @Transactional
    public void reclaim(ProxyReclaimed entry, UUID receivedBy) {
        remove(entry, receivedBy);
    }

    @Override
    @Transactional
    public void release(ProxyReleased entry, UUID releasedBy) {
        remove(entry, releasedBy);
    }

    @Override
    @Transactional
    public void releaseType(UUID itemTypeId) {
        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(itemTypeId)));
    }

    // The proxy goes, and the entries that carried its data, leaving only the tombstone, which says why it went.
    private void remove(JournalEntry tombstone, UUID by) {
        UUID itemId = proxyFor(tombstone.origin());
        if (!registerReader.findLinksForItem(itemId).isEmpty()) {
            throw new IllegalStateException("Proxy " + itemId + " still has links; remove them through the ledger first");
        }
        binaryAttachmentReconciler.reconcile(registerWriter.deleteItem(itemId));
        conformanceRegister.delete(itemId).ifPresent(inUse::touched);
        originWriter.forgetItemOrigin(itemId);
        journalWriter.purge(tombstone.origin());
        journalWriter.append(tombstone, itemId, by, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private UUID proxyFor(ForeignOrigin origin) {
        return origins.localItemId(origin)
                .orElseThrow(() -> new IllegalArgumentException("No proxy for item " + origin.id() + " from source '" + origin.source() + "'"));
    }
}
