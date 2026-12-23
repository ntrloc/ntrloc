/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;
import org.ntrloc.graph.configuration.access.lang.DateComparisonOperator;
import java.time.Instant;

// Dates get before/after instead of reusing generic >/< -- same reasoning as startsWith existing
// alongside like: a narrower, domain-appropriate operator an admin reads naturally, even though the
// underlying comparison is identical. One class with an operator field, same as NumberPredicate, for
// the same reason: every date comparison is safely interchangeable. valueTo is only used for BETWEEN.
public record DatePredicate(Context subject, DateComparisonOperator operator, Instant value, Instant valueTo) implements Predicate {
}
