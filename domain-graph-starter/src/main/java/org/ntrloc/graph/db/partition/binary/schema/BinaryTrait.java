package org.ntrloc.graph.db.partition.binary.schema;

import org.springframework.lang.Nullable;

import java.util.UUID;

public record BinaryTrait(UUID id, String name, @Nullable String description) {}
