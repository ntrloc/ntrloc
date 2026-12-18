package org.ntrloc.graph.db.partition.binary;

import org.ntrloc.graph.db.partition.schema.definition.PropertyType;

/** A dot-path some binary of a binary type holds in its fields document, with the type first observed for it. */
public record DiscoveredBinaryProperty(String path, PropertyType type) {
}
