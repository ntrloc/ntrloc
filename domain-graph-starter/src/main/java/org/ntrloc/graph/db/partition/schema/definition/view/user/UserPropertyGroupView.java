package org.ntrloc.graph.db.partition.schema.definition.view.user;

import org.springframework.lang.Nullable;

import java.util.List;

/** A group with something in it the user can see. */
public record UserPropertyGroupView(String name, @Nullable String description, List<UserPropertyView> properties,
                                    List<UserPropertyGroupView> groups) {
}
