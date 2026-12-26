/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;

/**
 * The text starts with a prefix.
 *
 * @param subject what it reads; inherited when absent
 * @param prefix the prefix
 */
public record StringStartsWithPredicate(Context subject, String prefix) implements StringPredicate {
}
