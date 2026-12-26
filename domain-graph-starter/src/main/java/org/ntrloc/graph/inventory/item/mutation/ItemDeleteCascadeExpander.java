/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.ledger.BinaryLinkDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkDeleteEntry;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Expands each item deletion into its cascade: its links' and binary links' deletions, and an empty update for each
 * surviving item it was linked to.
 */
@Component
public class ItemDeleteCascadeExpander {

    private final RegisterStoreReader registerStore;
    private final BinaryLinkRegisterReader binaryLinks;

    /**
     * Creates the expander.
     *
     * @param registerStore finds a deleted item's links
     * @param binaryLinks finds its binary links
     */
    public ItemDeleteCascadeExpander(RegisterStoreReader registerStore, BinaryLinkRegisterReader binaryLinks) {
        this.registerStore = registerStore;
        this.binaryLinks = binaryLinks;
    }

    /**
     * The entries, with a delete for each link of each item they delete.
     *
     * @param entries the entries
     * @return the entries, expanded
     */
    public List<LedgerEntry> expand(List<LedgerEntry> entries) {
        Set<UUID> deletedItemIds = new HashSet<>();
        for (LedgerEntry entry : entries) {
            if (entry instanceof ItemDeleteEntry e) deletedItemIds.add(e.itemId());
        }

        List<LedgerEntry> expanded = new ArrayList<>(entries);
        Set<UUID> linksAlreadyExpanded = new HashSet<>();

        for (LedgerEntry entry : entries) {
            if (!(entry instanceof ItemDeleteEntry itemDelete)) continue;

            // The item's binary links go with it; the binaries stay.
            binaryLinks.ofItem(itemDelete.itemId()).forEach(link -> expanded.add(new BinaryLinkDeleteEntry(link.linkId())));
            for (var linked : registerStore.findLinksForItem(itemDelete.itemId())) {
                if (!linksAlreadyExpanded.add(linked.linkId())) continue; // already expanded from the other side

                expanded.add(new ItemLinkDeleteEntry(linked.linkId()));
                if (!deletedItemIds.contains(linked.connectedItemId())) {
                    expanded.add(new ItemUpdateEntry(linked.connectedItemId(), Map.of(), Map.of(), Set.of(), Set.of(), Set.of()));
                }
            }
        }

        return expanded;
    }
}
