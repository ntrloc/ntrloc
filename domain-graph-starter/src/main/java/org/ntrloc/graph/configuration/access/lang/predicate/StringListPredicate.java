/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

/**
 * Membership/presence operators stay split (same type-safety reasoning as StringPredicate); size reduces to a number,
 * so StringListSizePredicate is a fielded class like NumberPredicate, not split further.
 */
public sealed interface StringListPredicate extends Predicate
        permits StringListIncludesPredicate, StringListExcludesPredicate,
        StringListIsEmptyPredicate, StringListIsNotEmptyPredicate, StringListSizePredicate {
}
