/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

/**
 * String operators aren't uniformly safe (startsWith/like don't make sense for a number), so unlike
 * NumberPredicate/DatePredicate this stays split -- one concrete class per operator.
 */
public sealed interface StringPredicate extends Predicate
        permits StringEqualsPredicate, StringNotEqualsPredicate, StringLikePredicate, StringStartsWithPredicate {
}
