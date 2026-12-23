/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import java.time.LocalDate;

public record DateRangeFacetFilter(String field, LocalDate from, LocalDate to) implements FacetFilter {}
