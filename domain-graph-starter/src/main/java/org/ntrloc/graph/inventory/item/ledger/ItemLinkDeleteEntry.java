package org.ntrloc.graph.inventory.item.ledger;

import java.util.UUID;

public record ItemLinkDeleteEntry(UUID linkId) implements LedgerEntry {
}
