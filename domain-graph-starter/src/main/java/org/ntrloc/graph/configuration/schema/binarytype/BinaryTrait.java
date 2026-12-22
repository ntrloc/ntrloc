package org.ntrloc.graph.configuration.schema.binarytype;

import org.springframework.lang.Nullable;

import java.util.UUID;

public record BinaryTrait(UUID id, String name, @Nullable String description) {}
