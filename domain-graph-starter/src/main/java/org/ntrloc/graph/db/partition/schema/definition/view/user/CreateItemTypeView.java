package org.ntrloc.graph.db.partition.schema.definition.view.user;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * An item type the caller may create. {@code supertype} names its parent when they can read that; {@code links}: the
 * ends they may add when creating, by the name this type gives each; {@code binaryLinks}: the binary links they may fill
 * then, by name.
 */
public record CreateItemTypeView(String name, @Nullable String description, @Nullable String supertype, List<CreatePropertyView> properties,
                                 List<CreatePropertyGroupView> groups, Map<String, CreateLinkView> links, Map<String, CreateBinaryLinkView> binaryLinks) {
}
