/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * An item changed: a property diff by id (absent unchanged, null cleared), state changes per machine, categories added
 * and removed (so two writers can't clobber each other), and machines ended. One entry with several facets, so a
 * coincident change reads as one. conformance: the structural revision a property write concludes; null without one.
 *
 * @param itemId the item
 * @param properties the diff, by property id
 * @param stateChanges the new state, by state machine id
 * @param stateMachinesEnded the state machines it left
 * @param categoriesAdded the categories added
 * @param categoriesRemoved the categories removed
 * @param conformance the structural revision a property write concludes; null without one
 */
public record ItemUpdateEntry(UUID itemId, Map<UUID, Object> properties, Map<UUID, UUID> stateChanges,
                               Set<UUID> stateMachinesEnded,
                               Set<CategoryAttribution> categoriesAdded, Set<CategoryAttribution> categoriesRemoved,
                               @org.springframework.lang.Nullable Conformance conformance) implements LedgerEntry {

    /**
     * An entry not yet stamped with its conformance.
     *
     * @param itemId the item
     * @param properties the diff, by property id
     * @param stateChanges the new state, by state machine id
     * @param stateMachinesEnded the state machines it left
     * @param categoriesAdded the categories added
     * @param categoriesRemoved the categories removed
     */
    public ItemUpdateEntry(UUID itemId, Map<UUID, Object> properties, Map<UUID, UUID> stateChanges, Set<UUID> stateMachinesEnded,
                           Set<CategoryAttribution> categoriesAdded, Set<CategoryAttribution> categoriesRemoved) {
        this(itemId, properties, stateChanges, stateMachinesEnded, categoriesAdded, categoriesRemoved, null);
    }

    /**
     * The same entry, stamped with its conformance.
     *
     * @param newConformance the conformance
     * @return the entry
     */
    public ItemUpdateEntry withConformance(Conformance newConformance) {
        return new ItemUpdateEntry(itemId, properties, stateChanges, stateMachinesEnded, categoriesAdded, categoriesRemoved, newConformance);
    }

    /** Empty for a facet missing from a stored entry, as for ItemCreateEntry. */
    public ItemUpdateEntry {
        if (properties == null) properties = Map.of();
        if (stateChanges == null) stateChanges = Map.of();
        if (stateMachinesEnded == null) stateMachinesEnded = Set.of();
        if (categoriesAdded == null) categoriesAdded = Set.of();
        if (categoriesRemoved == null) categoriesRemoved = Set.of();
    }
}
