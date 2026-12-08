package org.ntrloc.graph.db.partition.schema.definition.view.user;

import org.ntrloc.graph.db.partition.schema.definition.view.SortableFieldView;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * An item type the caller can read. {@code supertype} names its parent when they can read that too; {@code links} are
 * by the name this type gives each link; {@code sortableFields} are those of what they can read.
 */
public record ProjectionItemTypeView(String name, @Nullable String description, boolean abstractType, @Nullable String supertype,
                                     List<ProjectionPropertyView> properties, List<ProjectionPropertyGroupView> groups,
                                     Map<String, ProjectionLinkView> links, List<SortableFieldView> sortableFields) {
}
