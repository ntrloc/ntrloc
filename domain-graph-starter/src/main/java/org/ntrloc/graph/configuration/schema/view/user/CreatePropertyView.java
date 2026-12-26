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
 * A property the caller may set when creating. {@code values}: for a controlled list, those they may choose;
 * {@code prefill}: what their roles fill in to start with (a value, or a list of them for a set or list), if any.
 *
 * @param name its name
 * @param description its description
 * @param type its type
 * @param cardinality its cardinality
 * @param required whether a create must set it
 * @param values for a controlled list, those they may choose
 * @param prefill what their roles fill in to start with, if any
 */
public record CreatePropertyView(String name, @Nullable String description, PropertyType type, PropertyCardinality cardinality,
                                 boolean required, @Nullable List<AllowedControlledListValue> values, @Nullable Object prefill) {
}
