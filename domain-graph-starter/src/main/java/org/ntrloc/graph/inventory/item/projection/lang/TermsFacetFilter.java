/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import java.util.List;

/**
 * Items whose value for a property is one of these.
 *
 * @param field the property, by name
 * @param values the values
 * @param includeNull whether items with no value match too
 */
public record TermsFacetFilter(String field, List<String> values, boolean includeNull) implements FacetFilter {}
