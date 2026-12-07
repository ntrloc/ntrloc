package org.ntrloc.graph.db.partition.schema.event;

/**
 * This node's schema cache was rebuilt: after a schema change here or on another node, or the database being replaced.
 * Caches of what follows from the schema (revisions) drop what they hold.
 */
public record SchemaCacheRebuilt() {}
