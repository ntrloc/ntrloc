/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.ComparisonOperator;
import org.ntrloc.graph.configuration.access.lang.Context;

/**
 * The date list's size compared with a number.
 *
 * @param subject what it reads; inherited when absent
 * @param operator how values are compared
 * @param value the value compared with
 * @param valueTo the second bound, for BETWEEN
 */
public record DateListSizePredicate(Context subject, ComparisonOperator operator, int value, int valueTo) implements DateListPredicate {
}
