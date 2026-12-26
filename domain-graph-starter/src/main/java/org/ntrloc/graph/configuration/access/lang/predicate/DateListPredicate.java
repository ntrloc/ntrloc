/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

/**
 * Mirrors NumberListPredicate -- size/min/max are meaningful for a list of dates; sum/avg aren't, so they're omitted
 * rather than included as dead weight.
 */
public sealed interface DateListPredicate extends Predicate
        permits DateListIsEmptyPredicate, DateListIsNotEmptyPredicate, DateListSizePredicate,
        DateListMinPredicate, DateListMaxPredicate {
}
