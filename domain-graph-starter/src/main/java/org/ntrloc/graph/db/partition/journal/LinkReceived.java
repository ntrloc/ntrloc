package org.ntrloc.graph.db.partition.journal;

import java.util.UUID;

import org.ntrloc.graph.db.partition.register.RegisterLinkEndpoint;
import org.ntrloc.graph.peering.ForeignOrigin;

// A foreign link arrived (materialized-proxies-design §9.9): a link at its source between two items held here, at least
// one a copy. It's made here, of the lent link type linkTypeId, between those items' proxies; endpoints in local terms.
// Lent link types carry no properties yet, so neither does this.
public record LinkReceived(ForeignOrigin origin, UUID linkTypeId, RegisterLinkEndpoint endpointA, RegisterLinkEndpoint endpointB)
        implements JournalEntry {
}
