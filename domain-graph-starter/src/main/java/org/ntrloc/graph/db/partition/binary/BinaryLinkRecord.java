package org.ntrloc.graph.db.partition.binary;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** A binary link as seen from one end, through one perspective: the binary at the other end, and the link's properties by name. */
public record BinaryLinkRecord(UUID id, UUID otherBinaryId, Map<String, Object> properties, Instant createdAt) {

    public BinaryLinkRecord {
        properties = Map.copyOf(properties);
    }
}
