package org.ntrloc.graph.db.partition.schema.definition.view.admin;

import java.util.List;
import java.util.UUID;

/** A binary–binary link type: its properties, as AdminLinkView has an item link's. Groups is always empty. */
public record AdminBinaryBinaryLinkView(UUID id, List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
}
