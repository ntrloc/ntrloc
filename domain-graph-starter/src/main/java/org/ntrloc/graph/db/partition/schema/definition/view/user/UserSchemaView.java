package org.ntrloc.graph.db.partition.schema.definition.view.user;

import java.util.List;

/**
 * The schema as one user needs it to use the system: only the item types, properties and links their
 * roles let them see, by name -- no ids, nor how the schema is put together (traits, where a property
 * was inherited from) -- and, where they may create, what they may set when creating. What they may
 * change on an existing item is that item's to say (its projection), not the schema's. schemaRevision: the schema
 * revision it's at (docs/ntrloc-schema-evolution-plan.md step 1.2).
 */
public record UserSchemaView(List<UserItemTypeView> items, long schemaRevision) {
}
