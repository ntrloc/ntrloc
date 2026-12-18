package org.ntrloc.graph.db.partition.binary;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** A link followed from a binary: its properties, by name, and the binary at its other end. */
public record ProjectedBinaryLink(UUID linkId, Map<String, Object> properties, Instant createdAt, ProjectedBinary binary) {}
