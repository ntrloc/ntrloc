package org.ntrloc.graph.configuration.schema.binarytype;

/** Reads the binary type registry. Internal: callers use {@link BinarySchemaService}. */
interface BinarySchemaStoreReader {

    BinarySchema load();
}
