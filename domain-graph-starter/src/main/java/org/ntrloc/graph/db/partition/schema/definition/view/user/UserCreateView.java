package org.ntrloc.graph.db.partition.schema.definition.view.user;

import org.ntrloc.graph.db.partition.schema.AllowedValue;
import org.springframework.lang.Nullable;

import java.util.List;

/**
 * What the user may set a property to when creating: {@code values}, for a controlled list, are those
 * their creator roles allow (null: any of the list's); {@code prefill} is what a role fills in to start
 * with -- a value, or a list of them for a set or list property -- if any.
 */
public record UserCreateView(@Nullable List<AllowedValue> values, @Nullable Object prefill) {
}
