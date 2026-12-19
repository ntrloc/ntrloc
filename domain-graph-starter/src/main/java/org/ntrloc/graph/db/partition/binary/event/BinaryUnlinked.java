package org.ntrloc.graph.db.partition.binary.event;

import java.util.UUID;

/** A link between two binaries was removed (unlinked, or replaced as what it led to was made again), inside the writing transaction. */
public record BinaryUnlinked(UUID linkId) {
}
