/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * An item created. Properties, initial states and categories are keyed by id, never name, so the entry survives a
 * rename. conformance: the structural revision it's created at, stamped by the coordinator. Rebuild through the with*
 * methods, so a field added later is carried along.
 */
public record ItemCreateEntry(UUID itemId, UUID itemTypeId, Map<UUID, Object> properties,
                               Map<UUID, UUID> initialStates, Set<CategoryAttribution> initialCategories,
                               @org.springframework.lang.Nullable Conformance conformance) implements LedgerEntry {

    public ItemCreateEntry(UUID itemId, UUID itemTypeId, Map<UUID, Object> properties, Map<UUID, UUID> initialStates,
                           Set<CategoryAttribution> initialCategories) {
        this(itemId, itemTypeId, properties, initialStates, initialCategories, null);
    }

    public ItemCreateEntry withConformance(Conformance newConformance) {
        return new ItemCreateEntry(itemId, itemTypeId, properties, initialStates, initialCategories, newConformance);
    }
    public ItemCreateEntry withInitialCategories(Set<CategoryAttribution> newInitialCategories) {
        return new ItemCreateEntry(itemId, itemTypeId, properties, initialStates, newInitialCategories, conformance);
    }

    // Empty for a facet missing from a stored entry: Jackson gives records no defaults.
    public ItemCreateEntry {
        if (properties == null) properties = Map.of();
        if (initialStates == null) initialStates = Map.of();
        if (initialCategories == null) initialCategories = Set.of();
    }
}
