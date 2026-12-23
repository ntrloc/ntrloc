/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;
import org.ntrloc.graph.configuration.access.lang.DateComparisonOperator;
import java.time.Instant;

public record DateListMinPredicate(Context subject, DateComparisonOperator operator, Instant value, Instant valueTo) implements DateListPredicate {
}
