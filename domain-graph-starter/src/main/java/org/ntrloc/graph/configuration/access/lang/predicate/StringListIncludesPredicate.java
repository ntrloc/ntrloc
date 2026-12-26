/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;

/**
 * Set membership -- deliberately distinct from StringLikePredicate's substring match despite both reading as "contains"
 * in plain English. Different operand types, different semantics.
 *
 * @param subject what it reads; inherited when absent
 * @param value the value compared with
 */
public record StringListIncludesPredicate(Context subject, String value) implements StringListPredicate {
}
