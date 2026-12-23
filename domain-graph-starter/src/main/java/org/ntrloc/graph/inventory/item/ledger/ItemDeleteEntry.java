package org.ntrloc.graph.inventory.item.ledger;

import java.util.UUID;

public record ItemDeleteEntry(UUID itemId) implements LedgerEntry {
}
