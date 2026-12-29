/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.ledger.BinaryLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.BinaryLinkDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.BinaryLinkUpdateEntry;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkEndpoint;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkUpdateEntry;
import org.ntrloc.graph.inventory.item.RegisterLinkEndpoint;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaStore;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Drops what a mutation asks for that's already so: a mutation describes a desired state, and a no-op isn't ledgered or
 * seen by category pipelines. Runs first in prepare(). Item creates and deletes are never filtered. What's already so is
 * judged against the request as a whole: a link the request deletes doesn't make a create of the same link a no-op. A
 * create of a link that already exists is an upsert: the existing link takes the create's properties.
 */
@Component
public class NoOpMutationFilter {

    private final RegisterStoreReader registerStore;
    private final SchemaStore schemaStore;
    private final BinaryLinkRegisterReader binaryLinks;

    /**
     * Creates the filter.
     *
     * @param registerStore reads items and links as they are
     * @param schemaStore reads the schema
     * @param binaryLinks reads item–binary links
     */
    public NoOpMutationFilter(RegisterStoreReader registerStore, SchemaStore schemaStore, BinaryLinkRegisterReader binaryLinks) {
        this.registerStore = registerStore;
        this.schemaStore = schemaStore;
        this.binaryLinks = binaryLinks;
    }

    /**
     * The entries that would change something.
     *
     * @param entries the entries
     * @return those left
     */
    public List<LedgerEntry> filter(List<LedgerEntry> entries) {
        Set<UUID> deletedLinks = deletedLinks(entries);
        return entries.stream()
                .map(entry -> filterEntry(entry, deletedLinks))
                .filter(Objects::nonNull)
                .toList();
    }

    private static Set<UUID> deletedLinks(List<LedgerEntry> entries) {
        Set<UUID> deleted = new HashSet<>();
        for (LedgerEntry entry : entries) {
            switch (entry) {
                case ItemLinkDeleteEntry e -> deleted.add(e.linkId());
                case BinaryLinkDeleteEntry e -> deleted.add(e.linkId());
                default -> { /* only deletes change what's already so */ }
            }
        }
        return deleted;
    }

    /** Returns null for an entry that turned out to have nothing left to do. */
    private LedgerEntry filterEntry(LedgerEntry entry, Set<UUID> deletedLinks) {
        return switch (entry) {
            case ItemUpdateEntry e -> filterItemUpdate(e);
            case ItemLinkCreateEntry e -> filterLinkCreate(e, deletedLinks);
            case ItemLinkUpdateEntry e -> filterLinkUpdate(e);
            case ItemLinkDeleteEntry e -> filterLinkDelete(e);
            case BinaryLinkCreateEntry e -> filterBinaryLinkCreate(e, deletedLinks);
            case BinaryLinkUpdateEntry e -> filterBinaryLinkUpdate(e);
            case BinaryLinkDeleteEntry e -> binaryLinks.find(e.linkId()).isPresent() ? e : null;
            // Never a no-op: a create always makes something, a delete always removes it.
            case ItemCreateEntry _, ItemDeleteEntry _ -> entry;
        };
    }

    private ItemUpdateEntry filterItemUpdate(ItemUpdateEntry e) {
        UUID itemTypeId = registerStore.findItemTypeId(e.itemId()).orElse(null);
        if (itemTypeId == null) return e; // defensive only -- an update always targets an existing item

        Map<UUID, Object> properties = e.properties().isEmpty()
                ? Map.of()
                : dropNoOpProperties(e.properties(), registerStore.currentPropertiesById(e.itemId(), itemTypeId));

        Map<UUID, UUID> stateChanges = Map.of();
        Set<UUID> stateMachinesEnded = Set.of();
        if (!e.stateChanges().isEmpty() || !e.stateMachinesEnded().isEmpty()) {
            Map<UUID, UUID> currentStateIds = registerStore.currentStateIds(e.itemId());
            stateChanges = dropNoOpStateChanges(e.stateChanges(), currentStateIds);
            stateMachinesEnded = dropAlreadyEndedMachines(e.stateMachinesEnded(), currentStateIds);
        }

        if (properties.isEmpty() && stateChanges.isEmpty() && stateMachinesEnded.isEmpty()
                && e.categoriesAdded().isEmpty() && e.categoriesRemoved().isEmpty()) {
            return null;
        }
        return new ItemUpdateEntry(e.itemId(), properties, stateChanges, stateMachinesEnded, e.categoriesAdded(), e.categoriesRemoved());
    }

    private Map<UUID, Object> dropNoOpProperties(Map<UUID, Object> diff, Map<UUID, Object> current) {
        Map<UUID, Object> result = new HashMap<>();
        diff.forEach((propertyId, newValue) -> {
            if (!Objects.equals(newValue, current.get(propertyId))) {
                result.put(propertyId, newValue);
            }
        });
        return result;
    }

    private Map<UUID, UUID> dropNoOpStateChanges(Map<UUID, UUID> stateChanges, Map<UUID, UUID> currentStateIds) {
        Map<UUID, UUID> result = new HashMap<>();
        stateChanges.forEach((machineId, targetStateId) -> {
            if (!targetStateId.equals(currentStateIds.get(machineId))) result.put(machineId, targetStateId);
        });
        return result;
    }

    /**
     * "Ending" a machine the item isn't even currently participating in is already the desired end state -- nothing to
     * do.
     */
    private Set<UUID> dropAlreadyEndedMachines(Set<UUID> stateMachinesEnded, Map<UUID, UUID> currentStateIds) {
        Set<UUID> result = new HashSet<>();
        for (UUID machineId : stateMachinesEnded) {
            if (currentStateIds.containsKey(machineId)) result.add(machineId);
        }
        return result;
    }

    /**
     * to-1 (maxCardinality == 1): a link already present between this exact pair, which the request doesn't delete, is
     * the desired state already: the create becomes an update of that link's properties, if it changes any.
     * to-many (null/unbounded, or > 1): never a no-op -- a second link to the same target is a legitimate, distinct
     * link, not a duplicate of the first.
     */
    private LedgerEntry filterLinkCreate(ItemLinkCreateEntry e, Set<UUID> deletedLinks) {
        Optional<UUID> existing = existingLink(e, deletedLinks);
        return existing.isEmpty() ? e : filterLinkUpdate(new ItemLinkUpdateEntry(existing.get(), e.properties()));
    }

    private Optional<UUID> existingLink(ItemLinkCreateEntry e, Set<UUID> deletedLinks) {
        return existingItemLink(e.endpointA(), e.endpointB(), deletedLinks);
    }

    /**
     * The link a create between these ends would be already, if there is one: through a to-one perspective, the link
     * already between this exact pair, unless it's among those being deleted. Creating it again is an upsert of it.
     *
     * @param endpointA the create's first end
     * @param endpointB the create's second end
     * @param deletedLinks the links the request deletes
     * @return the existing link's id, or empty when the create makes a new link
     */
    public Optional<UUID> existingItemLink(ItemLinkEndpoint endpointA, ItemLinkEndpoint endpointB, Set<UUID> deletedLinks) {
        Integer maxCardinality = schemaStore.findPerspectiveById(endpointA.perspectiveId()).maxCardinality();
        if (maxCardinality == null || maxCardinality != 1) return Optional.empty();
        return registerStore.findExistingLinkId(toRegisterEndpoint(endpointA), toRegisterEndpoint(endpointB))
                .filter(existing -> !deletedLinks.contains(existing));
    }

    private ItemLinkUpdateEntry filterLinkUpdate(ItemLinkUpdateEntry e) {
        if (e.properties().isEmpty()) return null;
        UUID linkTypeId = registerStore.findLinkTypeId(e.linkId()).orElse(null);
        if (linkTypeId == null) return e; // defensive only -- an update always targets an existing link

        Map<UUID, Object> properties = dropNoOpProperties(e.properties(),
                registerStore.currentLinkPropertiesById(e.linkId(), linkTypeId));
        return properties.isEmpty() ? null : new ItemLinkUpdateEntry(e.linkId(), properties);
    }

    private ItemLinkDeleteEntry filterLinkDelete(ItemLinkDeleteEntry e) {
        return registerStore.linkExists(e.linkId()) ? e : null;
    }

    /**
     * As an item link's: through a binary link holding at most one, the item already holding this binary, through a
     * link the request doesn't delete, is the desired state already: an update of that link's properties, if any change.
     */
    private LedgerEntry filterBinaryLinkCreate(BinaryLinkCreateEntry e, Set<UUID> deletedLinks) {
        Optional<UUID> existing = existingLink(e, deletedLinks);
        return existing.isEmpty() ? e : filterBinaryLinkUpdate(new BinaryLinkUpdateEntry(existing.get(), e.properties()));
    }

    private Optional<UUID> existingLink(BinaryLinkCreateEntry e, Set<UUID> deletedLinks) {
        return existingBinaryLink(e.itemId(), e.perspectiveId(), e.binaryId(), deletedLinks);
    }

    /**
     * The binary link attaching this binary would be already, if there is one: through a binary link holding at most
     * one, the item's link to this very binary, unless it's among those being deleted. Attaching it again is an upsert.
     *
     * @param itemId the item
     * @param perspectiveId the binary link perspective
     * @param binaryId the binary
     * @param deletedLinks the binary links the request deletes
     * @return the existing link's id, or empty when attaching makes a new link
     */
    public Optional<UUID> existingBinaryLink(UUID itemId, UUID perspectiveId, UUID binaryId, Set<UUID> deletedLinks) {
        Integer maxCardinality = schemaStore.findBinaryLinkPerspective(perspectiveId).map(SchemaStore.BinaryLinkPerspectiveRecord::maxCardinality)
                .orElse(null);
        if (maxCardinality == null || maxCardinality != 1) return Optional.empty();
        return binaryLinks.ofItem(itemId).stream()
                .filter(l -> l.perspectiveId().equals(perspectiveId) && l.binaryId().equals(binaryId) && !deletedLinks.contains(l.linkId()))
                .map(l -> l.linkId()).findFirst();
    }

    private BinaryLinkUpdateEntry filterBinaryLinkUpdate(BinaryLinkUpdateEntry e) {
        if (e.properties().isEmpty()) return null;
        Map<UUID, Object> current = binaryLinks.find(e.linkId()).map(l -> l.properties()).orElse(Map.of());
        Map<UUID, Object> properties = dropNoOpProperties(e.properties(), current);
        return properties.isEmpty() ? null : new BinaryLinkUpdateEntry(e.linkId(), properties);
    }

    private RegisterLinkEndpoint toRegisterEndpoint(ItemLinkEndpoint endpoint) {
        return new RegisterLinkEndpoint(endpoint.perspectiveId(), endpoint.itemId());
    }
}
