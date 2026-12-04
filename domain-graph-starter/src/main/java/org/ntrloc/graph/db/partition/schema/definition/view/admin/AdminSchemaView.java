package org.ntrloc.graph.db.partition.schema.definition.view.admin;

import java.util.List;

// schemaRevision: the schema revision this is the schema at (docs/ntrloc-schema-evolution-plan.md step 1.2).
public record AdminSchemaView(List<AdminItemDefinitionView> items, List<AdminTraitDefinitionView> traits,
                             List<AdminLinkView> links, List<PropertyTypeView> propertyTypes,
                             List<AdminControlledListView> controlledLists, long schemaRevision) {
}
