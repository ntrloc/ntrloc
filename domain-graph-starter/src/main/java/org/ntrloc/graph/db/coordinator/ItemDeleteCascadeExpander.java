package org.ntrloc.graph.db.coordinator;

import org.ntrloc.graph.db.partition.ledger.BinaryLinkDeleteEntry;
import org.ntrloc.graph.db.partition.ledger.ItemDeleteEntry;
import org.ntrloc.graph.db.partition.ledger.ItemUpdateEntry;
import org.ntrloc.graph.db.partition.ledger.LedgerEntry;
import org.ntrloc.graph.db.partition.ledger.ItemLinkDeleteEntry;
import org.ntrloc.graph.db.partition.register.BinaryLinkRegisterReader;
import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// Expands each ItemDeleteEntry into the full cascade (Section 9 of the ledger design): the
// item's own DELETE, a ItemLinkDeleteEntry per link it's currently party to, a BinaryLinkDeleteEntry per binary it
// holds, and an empty-diff
// ItemUpdateEntry for each surviving connected item -- unless that item is also being deleted
// in this same batch, in which case it needs no ripple entry (its own DELETE already
// supersedes everything about it, links included).
@Component
public class ItemDeleteCascadeExpander {

    private final RegisterStoreReader registerStore;
    private final BinaryLinkRegisterReader binaryLinks;

    public ItemDeleteCascadeExpander(RegisterStoreReader registerStore, BinaryLinkRegisterReader binaryLinks) {
        this.registerStore = registerStore;
        this.binaryLinks = binaryLinks;
    }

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
