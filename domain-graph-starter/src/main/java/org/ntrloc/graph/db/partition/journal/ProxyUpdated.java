package org.ntrloc.graph.db.partition.journal;

import java.util.Map;

import org.ntrloc.graph.peering.ForeignOrigin;

// New values for some of a proxy's properties, as its origin sent them. A diff, keyed by local property id.
public record ProxyUpdated(ForeignOrigin origin, Map<java.util.UUID, Object> properties) implements JournalEntry {
    public ProxyUpdated {
        if (properties == null) properties = Map.of();
    }
}
