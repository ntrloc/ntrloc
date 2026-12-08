package org.ntrloc.graph.db.partition.schema;

import java.util.List;
import java.util.UUID;

/**
 * Published in the schema transaction when link types get a new revision: their links behind it may now be promoted
 * (docs/ntrloc-schema-evolution-plan.md step 4.2).
 */
public record LinkRevisionsMade(List<UUID> linkTypeIds) {}
