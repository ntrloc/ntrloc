package org.ntrloc.graph.db.partition.schema.event;

/**
 * Published (as a Spring application event) on the node that applied a batch of schema mutations, after
 * the transaction has committed and the schema cache has been rebuilt -- so a listener reads the new
 * schema. Other nodes don't get it: whatever a listener writes reaches them through its own channels.
 */
@SuppressWarnings("java:S2094")
public record SchemaAppliedEvent() {}
