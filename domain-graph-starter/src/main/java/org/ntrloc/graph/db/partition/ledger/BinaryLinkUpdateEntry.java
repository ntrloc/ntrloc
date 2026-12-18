package org.ntrloc.graph.db.partition.ledger;

import java.util.Map;
import java.util.UUID;

/** A change to an item–binary link's properties, as a diff keyed by property id (a null value clears one). */
public record BinaryLinkUpdateEntry(UUID linkId, Map<UUID, Object> properties) implements LedgerEntry {
    public BinaryLinkUpdateEntry {
        properties = properties == null ? Map.of() : properties;
    }
}
