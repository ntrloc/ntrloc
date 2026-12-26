/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;

/**
 * The text list has a value.
 *
 * @param subject what it reads; inherited when absent
 */
public record StringListIsNotEmptyPredicate(Context subject) implements StringListPredicate {
}
