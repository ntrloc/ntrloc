package org.ntrloc.graph.db.partition.schema.definition.view.user;

import org.springframework.lang.Nullable;

import java.util.List;

/** A group with something in it the caller may set when creating. */
public record CreatePropertyGroupView(String name, @Nullable String description, List<CreatePropertyView> properties,
                                      List<CreatePropertyGroupView> groups) {
}
