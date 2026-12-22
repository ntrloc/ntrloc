package org.ntrloc.graph.inventory.binary.projection;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** A link followed from a binary: its properties, by name, and the binary at its other end. */
public record ProjectedBinaryBinaryLink(UUID linkId, Map<String, Object> properties, Instant createdAt, ProjectedBinary binary) {}
