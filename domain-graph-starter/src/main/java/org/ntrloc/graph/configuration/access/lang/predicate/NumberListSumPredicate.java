/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.ComparisonOperator;
import org.ntrloc.graph.configuration.access.lang.Context;

/**
 * Aggregate-of-values, not a count of matching instances -- a distinct operation from CountedPredicate's
 * quantification. No "any"/"all" version of a sum exists, which is exactly why this collapses to one fielded class
 * instead of needing per-operator splitting.
 */
public record NumberListSumPredicate(Context subject, ComparisonOperator operator, Number value, Number valueTo) implements NumberListPredicate {
}
