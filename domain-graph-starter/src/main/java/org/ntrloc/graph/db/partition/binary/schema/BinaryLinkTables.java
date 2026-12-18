package org.ntrloc.graph.db.partition.binary.schema;

import java.util.UUID;

/**
 * Each binary link type's own register table, holding its links' properties. The link register owns these tables;
 * {@link BinaryTypeRegistrar} asks for one when it registers a link type.
 */
public interface BinaryLinkTables {

    /** Creates the link type's table if it doesn't exist yet. */
    void ensureTableFor(UUID linkTypeId);
}
