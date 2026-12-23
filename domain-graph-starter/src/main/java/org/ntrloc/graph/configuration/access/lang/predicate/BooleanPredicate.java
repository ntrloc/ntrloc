/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

public sealed interface BooleanPredicate extends Predicate permits IsTruePredicate, IsFalsePredicate {
}
