/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;

import java.util.Set;

/**
 * A property type, and the cardinalities a property of it may have.
 *
 * @param type the type
 * @param validCardinalities the cardinalities
 */
public record PropertyTypeView(PropertyType type, Set<PropertyCardinality> validCardinalities) {
}
