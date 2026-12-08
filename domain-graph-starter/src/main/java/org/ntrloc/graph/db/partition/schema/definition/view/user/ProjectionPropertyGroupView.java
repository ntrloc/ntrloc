package org.ntrloc.graph.db.partition.schema.definition.view.user;

import org.springframework.lang.Nullable;

import java.util.List;

/** A group with something in it the caller can read. */
public record ProjectionPropertyGroupView(String name, @Nullable String description, List<ProjectionPropertyView> properties,
                                          List<ProjectionPropertyGroupView> groups) {
}
