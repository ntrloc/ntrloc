package org.ntrloc.graph.db.partition.schema.definition.view.user;

import org.springframework.lang.Nullable;

import java.util.List;

/**
 * A binary link the caller may fill when creating. {@code accepts}: the binary type or trait it takes (null: any binary);
 * {@code min} and {@code max} (null: any number): how many binaries a new item needs and may hold; its properties: what
 * they may set on each link.
 */
public record CreateBinaryLinkView(@Nullable String description, @Nullable String accepts, int min, @Nullable Integer max,
                                   List<CreatePropertyView> properties, List<CreatePropertyGroupView> groups) {
}
