package org.ntrloc.graph.inventory.item.ledger;

import java.util.UUID;

/** An item–binary link removed: the item no longer holds the binary through it. The binary itself stays. */
public record BinaryLinkDeleteEntry(UUID linkId) implements LedgerEntry {
}
