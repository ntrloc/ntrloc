package org.ntrloc.graph.db.partition.ledger;

import java.util.UUID;

public record ItemLinkDeleteEntry(UUID linkId) implements LedgerEntry {
}
