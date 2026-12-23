/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

// properties is a diff keyed by property id, not name (see ItemCreateEntry): an absent key
// leaves that property unchanged, a null value clears it. stateChanges is the same kind of
// sparse delta, one entry per state machine actually transitioning (an absent machine id is left
// alone). categoriesAdded/categoriesRemoved are set deltas, not a wholesale replacement -- unlike state
// (one value per machine, so "replace" and "diff" are the same operation), an item can carry
// several independent categories, and two different writers touching different categories in the same
// transaction must not be able to clobber each other by each submitting "the new complete set."
//
// stateMachinesEnded is the counterpart to stateChanges for the END pseudostate: the listed
// machine ids are removed from the item's _state entirely (the item stops participating), rather
// than moved to a new current state. No tombstone -- re-entry via START is valid, so "ended" and
// "never started" are the same register shape.
//
// One entry, four optional facets -- not four entry types -- because a coincident change (say,
// a state transition that also adjusts a property) shows up as one ledger row with multiple
// populated facets, which is a much stronger and more legible signal of relatedness for an admin
// reading the ledger than two separate rows correlated only by a shared transaction_id.
//
// conformance: a property write's conclusion about the item's structural revision (docs/ntrloc-schema-evolution-plan.md
// decisions 12-13), stamped by the coordinator as it prepares the entry; null for an entry that writes no properties.
public record ItemUpdateEntry(UUID itemId, Map<UUID, Object> properties, Map<UUID, UUID> stateChanges,
                               Set<UUID> stateMachinesEnded,
                               Set<CategoryAttribution> categoriesAdded, Set<CategoryAttribution> categoriesRemoved,
                               @org.springframework.lang.Nullable Conformance conformance) implements LedgerEntry {

    public ItemUpdateEntry(UUID itemId, Map<UUID, Object> properties, Map<UUID, UUID> stateChanges, Set<UUID> stateMachinesEnded,
                           Set<CategoryAttribution> categoriesAdded, Set<CategoryAttribution> categoriesRemoved) {
        this(itemId, properties, stateChanges, stateMachinesEnded, categoriesAdded, categoriesRemoved, null);
    }

    public ItemUpdateEntry withConformance(Conformance newConformance) {
        return new ItemUpdateEntry(itemId, properties, stateChanges, stateMachinesEnded, categoriesAdded, categoriesRemoved, newConformance);
    }

    // Same null-normalizing compact constructor as ItemCreateEntry, same reason: a stored ledger
    // payload missing one of these facets (predates categories being written at all, e.g.) would
    // otherwise deserialize it as null instead of empty.
    public ItemUpdateEntry {
        if (properties == null) properties = Map.of();
        if (stateChanges == null) stateChanges = Map.of();
        if (stateMachinesEnded == null) stateMachinesEnded = Set.of();
        if (categoriesAdded == null) categoriesAdded = Set.of();
        if (categoriesRemoved == null) categoriesRemoved = Set.of();
    }
}
