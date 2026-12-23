/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import java.math.BigDecimal;

public record RangeFacetFilter(String field, BigDecimal from, BigDecimal to) implements FacetFilter {}
