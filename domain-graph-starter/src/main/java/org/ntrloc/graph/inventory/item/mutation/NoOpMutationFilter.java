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
import java.util.Set;
import java.util.UUID;

// A mutation describes a *desired* state, not a command to blindly record -- if the system is
// already in the state being asked for, there's nothing to do and nothing worth ledgering. This
// runs first in LedgerRegisterCoordinatorImpl.prepare(), before cascade expansion and before
// pipeline category evaluation: a no-op property "change" must never register as a changed fact for
// PipelineCategoryDecisionService's watch-scoped lookup either, or a repeated no-op mutation would
// still pay to re-evaluate every pipeline watching that property.
//
// An entry that turns out to have nothing left to do is dropped entirely -- not ledgered as an
// empty facet. A request that's entirely no-op still prepares and commits normally (see
// LedgerRegisterCoordinatorImpl's own class comment); it just produces zero ledger rows.
//
// ItemCreateEntry/ItemDeleteEntry are never filtered here -- a freshly minted id can't already
// equal anything, and "delete an item that's already gone" is a different question this doesn't
// attempt to answer.
@Component
public class NoOpMutationFilter {

    private final RegisterStoreReader registerStore;
    private final SchemaStore schemaStore;
    private final BinaryLinkRegisterReader binaryLinks;

    public NoOpMutationFilter(RegisterStoreReader registerStore, SchemaStore schemaStore, BinaryLinkRegisterReader binaryLinks) {
        this.registerStore = registerStore;
        this.schemaStore = schemaStore;
        this.binaryLinks = binaryLinks;
    }

    public List<LedgerEntry> filter(List<LedgerEntry> entries) {
        return entries.stream()
                .map(this::filterEntry)
                .filter(Objects::nonNull)
                .toList();
    }

    // Returns null for an entry that turned out to have nothing left to do.
    private LedgerEntry filterEntry(LedgerEntry entry) {
        return switch (entry) {
            case ItemUpdateEntry e -> filterItemUpdate(e);
            case ItemLinkCreateEntry e -> filterLinkCreate(e);
            case ItemLinkUpdateEntry e -> filterLinkUpdate(e);
            case ItemLinkDeleteEntry e -> filterLinkDelete(e);
            case BinaryLinkCreateEntry e -> filterBinaryLinkCreate(e);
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

    // "Ending" a machine the item isn't even currently participating in is already the desired
    // end state -- nothing to do.
    private Set<UUID> dropAlreadyEndedMachines(Set<UUID> stateMachinesEnded, Map<UUID, UUID> currentStateIds) {
        Set<UUID> result = new HashSet<>();
        for (UUID machineId : stateMachinesEnded) {
            if (currentStateIds.containsKey(machineId)) result.add(machineId);
        }
        return result;
    }

    // to-1 (maxCardinality == 1): a link already present between this exact pair is the desired
    // state already, a no-op. to-many (null/unbounded, or > 1): never a no-op -- a second link to
    // the same target is a legitimate, distinct link, not a duplicate of the first.
    private ItemLinkCreateEntry filterLinkCreate(ItemLinkCreateEntry e) {
        Integer maxCardinality = schemaStore.findPerspectiveById(e.endpointA().perspectiveId()).maxCardinality();
        if (maxCardinality == null || maxCardinality != 1) return e;
        boolean alreadyLinked = registerStore.findExistingLinkId(
                toRegisterEndpoint(e.endpointA()), toRegisterEndpoint(e.endpointB())).isPresent();
        return alreadyLinked ? null : e;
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

    // As an item link's: through a binary link holding at most one, the item already holding this binary is a no-op.
    private BinaryLinkCreateEntry filterBinaryLinkCreate(BinaryLinkCreateEntry e) {
        Integer maxCardinality = schemaStore.findBinaryLinkPerspective(e.perspectiveId()).map(SchemaStore.BinaryLinkPerspectiveRecord::maxCardinality)
                .orElse(null);
        if (maxCardinality == null || maxCardinality != 1) return e;
        boolean alreadyHeld = binaryLinks.ofItem(e.itemId()).stream()
                .anyMatch(l -> l.perspectiveId().equals(e.perspectiveId()) && l.binaryId().equals(e.binaryId()));
        return alreadyHeld ? null : e;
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
