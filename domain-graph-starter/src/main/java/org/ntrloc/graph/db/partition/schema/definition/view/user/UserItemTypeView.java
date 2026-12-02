package org.ntrloc.graph.db.partition.schema.definition.view.user;

import org.ntrloc.graph.db.partition.schema.definition.view.SortableFieldView;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * An item type the user can see. {@code supertype} names its parent when the user can see that too;
 * {@code creatable} says whether they may create one. {@code links} are by the name this type gives
 * each link; {@code sortableFields} are those of what they can read.
 */
public record UserItemTypeView(String name, @Nullable String description, boolean abstractType, @Nullable String supertype,
                               boolean creatable, List<UserPropertyView> properties, List<UserPropertyGroupView> groups,
                               Map<String, UserLinkView> links, List<SortableFieldView> sortableFields) {
}
