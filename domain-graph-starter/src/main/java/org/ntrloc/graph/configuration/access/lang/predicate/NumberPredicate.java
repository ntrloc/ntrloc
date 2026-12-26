/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.ComparisonOperator;
import org.ntrloc.graph.configuration.access.lang.Context;

/**
 * Every numeric comparison is safely interchangeable -- no type-mismatch risk the way a string operator would have --
 * so this is one class with an operator field, not six. valueTo is only used when operator is BETWEEN; null otherwise.
 *
 * @param subject what it reads; inherited when absent
 * @param operator how values are compared
 * @param value the value compared with
 * @param valueTo the second bound, for BETWEEN
 */
public record NumberPredicate(Context subject, ComparisonOperator operator, Number value, Number valueTo) implements Predicate {
}
