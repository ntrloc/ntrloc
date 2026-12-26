/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import java.math.BigDecimal;

/**
 * Items whose number property falls in a range.
 *
 * @param field the property, by name
 * @param from the lower bound
 * @param to the upper bound
 */
public record RangeFacetFilter(String field, BigDecimal from, BigDecimal to) implements FacetFilter {}
