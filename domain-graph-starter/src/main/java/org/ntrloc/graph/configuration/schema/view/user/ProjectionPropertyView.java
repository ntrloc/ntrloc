/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.user;

import org.ntrloc.graph.configuration.schema.list.AllowedControlledListValue;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.springframework.lang.Nullable;

import java.util.List;

/**
 * A property the caller can read.
 *
 * @param name its name
 * @param description its description
 * @param type its type
 * @param cardinality the widest any revision in use gives it, so a set or list while any item may still hold one
 * @param deprecated whether its values can't be set or changed
 * @param values a controlled list's values
 * @param facetable whether its values may be counted (asked for as a facet); asking for any other's is refused
 */
public record ProjectionPropertyView(String name, @Nullable String description, PropertyType type, PropertyCardinality cardinality,
                                     boolean deprecated, @Nullable List<AllowedControlledListValue> values,
                                     boolean facetable) {
}
