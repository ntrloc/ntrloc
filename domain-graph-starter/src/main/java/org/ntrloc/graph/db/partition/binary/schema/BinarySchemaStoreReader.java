package org.ntrloc.graph.db.partition.binary.schema;

/** Reads the binary type registry. Internal: callers use {@link BinarySchemaService}. */
interface BinarySchemaStoreReader {

    BinarySchema load();
}
