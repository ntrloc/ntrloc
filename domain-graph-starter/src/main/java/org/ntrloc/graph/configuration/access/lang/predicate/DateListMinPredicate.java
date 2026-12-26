/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;
import org.ntrloc.graph.configuration.access.lang.DateComparisonOperator;
import java.time.Instant;

/**
 * The date list's earliest date compared with a given one.
 *
 * @param subject what it reads; inherited when absent
 * @param operator how values are compared
 * @param value the value compared with
 * @param valueTo the second bound, for BETWEEN
 */
public record DateListMinPredicate(Context subject, DateComparisonOperator operator, Instant value, Instant valueTo) implements DateListPredicate {
}
