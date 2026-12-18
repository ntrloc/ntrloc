package org.ntrloc.graph.db.partition.binary.schema;

import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * A property known in advance, declared by a binary type, a trait or a link (exactly one of the three parents is set).
 */
public record BinaryPropertyDefinition(UUID id, String name, @Nullable String description, PropertyType type,
                                       PropertyUsage usage, @Nullable UUID parentTypeId, @Nullable UUID parentTraitId,
                                       @Nullable UUID parentLinkId) {}
