package org.ntrloc.graph.db.partition.query;

/** Which records to return: {@code limit} of them, after skipping {@code offset}. */
public record Page(int offset, int limit) {}
