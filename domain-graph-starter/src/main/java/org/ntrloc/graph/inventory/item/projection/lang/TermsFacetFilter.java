/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import java.util.List;

public record TermsFacetFilter(String field, List<String> values, boolean includeNull) implements FacetFilter {}
