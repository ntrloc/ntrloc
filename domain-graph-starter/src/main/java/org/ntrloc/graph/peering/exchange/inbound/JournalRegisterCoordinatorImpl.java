/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.exchange.inbound.journal.BinaryLinkReceived;
import org.ntrloc.graph.peering.exchange.inbound.journal.BinaryLinkRemoved;
import org.ntrloc.graph.peering.exchange.inbound.journal.JournalEntry;
import org.ntrloc.graph.peering.exchange.inbound.journal.JournalStoreWriter;
import org.ntrloc.graph.peering.exchange.inbound.journal.LinkReceived;
import org.ntrloc.graph.peering.exchange.inbound.journal.LinkRemoved;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReceived;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReclaimed;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReleased;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyUpdated;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.LentKind;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.inventory.item.mutation.ItemCardinality;
import org.ntrloc.graph.inventory.item.mutation.ItemRevisions;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.inventory.item.conformance.InUse;
import org.ntrloc.graph.configuration.schema.mutation.DeleteItemDefinitionMutation;
import org.ntrloc.graph.inventory.item.ledger.Conformance;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.inventory.item.RegisterStoreWriter;
import org.ntrloc.graph.inventory.item.StagingContext;
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisions;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionStore.Latest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stages and commits each register change in the one transaction (the register's own staging is how a row is written;
 * there's no prepared state to keep here). Conformance and link counts are posted as the ledger side posts them for a
 * local item, so a proxy reads like any other item.
 */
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
    private final org.ntrloc.graph.inventory.item.BinaryLinkRegisterWriter binaryLinks;
    private final InUse inUse;

    /**
     * Creates the coordinator.
     *
     * @param journalWriter appends journal entries
     * @param registerReader reads the register
     * @param registerWriter writes the register
     * @param origins maps foreign things to local ones
     * @param originWriter records origin mappings
     * @param schemaService makes and removes lent types and traits
     * @param structuralRevisions revisions of types
     * @param itemRevisions revisions of items
     * @param conformanceRegister posts conformance
     * @param itemCardinality posts link counts
     * @param inUse what's in use, for removals
     * @param binaryLinks writes item–binary links
     */
    public JournalRegisterCoordinatorImpl(JournalStoreWriter journalWriter, RegisterStoreReader registerReader,
                                          RegisterStoreWriter registerWriter, PeeringOrigins origins, PeeringOriginWriter originWriter,
                                          SchemaService schemaService, StructuralRevisions structuralRevisions, ItemRevisions itemRevisions,
                                          ConformanceRegister conformanceRegister, ItemCardinality itemCardinality, InUse inUse,
                                          org.ntrloc.graph.inventory.item.BinaryLinkRegisterWriter binaryLinks) {
        this.binaryLinks = binaryLinks;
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
    public UUID receiveTrait(ForeignOrigin traitOrigin, CreateTraitDefinitionMutation definition) {
        UUID traitId = createTrait(definition);
        originWriter.recordTraitOrigin(traitId, traitOrigin);
        return traitId;
    }

    @Override
    @Transactional
    public UUID receiveTraitAgain(ForeignOrigin traitOrigin, CreateTraitDefinitionMutation definition) {
        UUID traitId = createTrait(definition);
        originWriter.remapTraitOrigin(traitOrigin, traitId);
        return traitId;
    }

    private UUID createTrait(CreateTraitDefinitionMutation definition) {
        schemaService.applyMutations(List.of(definition));
        return schemaService.getAdminSchema().traits().stream()
                .filter(t -> t.name().equals(definition.name()))
                .findFirst().orElseThrow().id();
    }

    @Override
    @Transactional
    public void recordPropertyOrigins(Map<UUID, ForeignOrigin> properties) {
        properties.forEach(originWriter::recordPropertyOrigin);
    }

    @Override
    @Transactional
    public void releaseTrait(UUID traitId) {
        schemaService.applyMutations(List.of(new DeleteTraitDefinitionMutation(traitId)));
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

        registerWriter.stageItemCreate(itemId, itemTypeId, entry.properties(), Map.of(), new StagingContext(transactionId, receivedBy, now));
        registerWriter.commitItem(itemId, transactionId, UUID.randomUUID());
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
            registerWriter.stageItemChange(itemId, entry.properties(), Map.of(), Set.of(), new StagingContext(transactionId, receivedBy, now));
            registerWriter.commitItem(itemId, transactionId, UUID.randomUUID());
            Integer before = conformanceRegister.lock(itemId).map(Conformance::revision).orElse(null);
            conformanceRegister.put(itemId, itemTypeId, concluded);
            if (before != null && before != concluded.revision()) inUse.touched(itemTypeId);
        }
        journalWriter.append(entry, itemId, receivedBy, now);
    }

    @Override
    @Transactional
    public UUID receiveLink(LinkReceived entry, UUID receivedBy) {
        UUID linkId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        registerWriter.stageLinkCreate(linkId, entry.linkTypeId(), entry.endpointA(), entry.endpointB(), Map.of(),
                new StagingContext(transactionId, receivedBy, now));
        registerWriter.commitLink(linkId, transactionId, UUID.randomUUID());
        itemCardinality.post(new ItemCardinality.Changed(ends(List.of(entry.endpointA(), entry.endpointB())), Map.of()));
        originWriter.recordLinkOrigin(linkId, entry.origin());
        journalWriter.append(entry, linkId, receivedBy, now);
        return linkId;
    }

    @Override
    @Transactional
    public void removeLink(LinkRemoved entry, UUID removedBy) {
        UUID linkId = origins.localLinkId(entry.origin())
                .orElseThrow(() -> new IllegalArgumentException("No link received for " + entry.origin()));
        var endpoints = registerReader.findLinkEndpoints(linkId);
        registerWriter.deleteLink(linkId);
        itemCardinality.post(new ItemCardinality.Changed(ends(endpoints), Map.of()));
        originWriter.forgetLinkOrigin(linkId);
        journalWriter.purge(entry.origin());
        journalWriter.append(entry, linkId, removedBy, OffsetDateTime.now(ZoneOffset.UTC));
    }

    // Not published as an ItemBinaryLinkEvent: that's for local changes, and nothing here processes a received binary.
    @Override
    @Transactional
    public UUID receiveBinaryLink(BinaryLinkReceived entry, UUID receivedBy) {
        UUID linkId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        binaryLinks.stageCreate(linkId, entry.linkTypeId(), entry.perspectiveId(), entry.itemId(), entry.binaryId(), Map.of(),
                new StagingContext(transactionId, receivedBy, now));
        binaryLinks.commit(linkId, transactionId, UUID.randomUUID());
        originWriter.recordLinkOrigin(linkId, entry.origin());
        journalWriter.append(entry, linkId, receivedBy, now);
        return linkId;
    }

    @Override
    @Transactional
    public void removeBinaryLink(BinaryLinkRemoved entry, UUID removedBy) {
        UUID linkId = origins.localLinkId(entry.origin())
                .orElseThrow(() -> new IllegalArgumentException("No binary link received for " + entry.origin()));
        binaryLinks.delete(linkId);
        originWriter.forgetLinkOrigin(linkId);
        journalWriter.purge(entry.origin());
        journalWriter.append(entry, linkId, removedBy, OffsetDateTime.now(ZoneOffset.UTC));
    }

    /** Each end's perspective, per item: whose link counts a link's coming or going changes. */
    private static Map<UUID, Set<UUID>> ends(List<org.ntrloc.graph.inventory.item.RegisterLinkEndpoint> endpoints) {
        Map<UUID, Set<UUID>> ends = new java.util.HashMap<>();
        endpoints.forEach(end -> ends.computeIfAbsent(end.itemId(), _ -> new HashSet<>()).add(end.perspectiveId()));
        return ends;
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

    /** The proxy goes, and the entries that carried its data, leaving only the tombstone, which says why it went. */
    private void remove(JournalEntry tombstone, UUID by) {
        UUID itemId = proxyFor(tombstone.origin());
        if (!registerReader.findLinksForItem(itemId).isEmpty()) {
            throw new IllegalStateException("Proxy " + itemId + " still has links; remove them through the ledger first");
        }
        registerWriter.deleteItem(itemId);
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
