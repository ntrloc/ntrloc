package org.ntrloc.graph.db.partition.schema.definition.view.user;

import org.ntrloc.graph.db.partition.schema.AllowedValue;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.springframework.lang.Nullable;

import java.util.List;

/**
 * A property the caller may set when creating. {@code values}: for a controlled list, those they may choose;
 * {@code prefill}: what their roles fill in to start with (a value, or a list of them for a set or list), if any.
 */
public record CreatePropertyView(String name, @Nullable String description, PropertyType type, PropertyCardinality cardinality,
                                 boolean required, @Nullable List<AllowedValue> values, @Nullable Object prefill) {
}
