/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import java.time.LocalDate;

/**
 * Items whose date property falls in a range.
 *
 * @param field the property, by name
 * @param from the first day
 * @param to the last day
 */
public record DateRangeFacetFilter(String field, LocalDate from, LocalDate to) implements FacetFilter {}
