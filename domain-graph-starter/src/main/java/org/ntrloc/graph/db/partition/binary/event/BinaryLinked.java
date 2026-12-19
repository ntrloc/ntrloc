package org.ntrloc.graph.db.partition.binary.event;

import java.util.UUID;

/**
 * The system linked two binaries (a rendition to its original, a keyframe to its video), inside the writing transaction.
 * Peering listens, to send the link with copies (materialized-proxies-design §9.11).
 */
public record BinaryLinked(UUID linkId, UUID binaryA, UUID binaryB) {
}
