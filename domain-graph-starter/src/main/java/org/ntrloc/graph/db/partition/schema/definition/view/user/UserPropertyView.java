package org.ntrloc.graph.db.partition.schema.definition.view.user;

import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.AllowedValue;
import org.springframework.lang.Nullable;

import java.util.List;

/**
 * A property the user can read, or set when creating. {@code values} lists a controlled list's values;
 * {@code create} is there only when they may set it when creating.
 */
public record UserPropertyView(String name, @Nullable String description, PropertyType type, PropertyCardinality cardinality,
                               boolean required, @Nullable List<AllowedValue> values, @Nullable UserCreateView create) {
}
