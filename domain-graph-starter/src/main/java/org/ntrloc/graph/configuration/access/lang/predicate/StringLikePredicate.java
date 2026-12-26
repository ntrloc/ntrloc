/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;

/**
 * General-purpose string pattern match (substring/wildcard). Kept distinct from StringStartsWithPredicate deliberately
 * -- the narrower operator spares an admin from having to write wildcard syntax for the common prefix case.
 *
 * @param subject what it reads; inherited when absent
 * @param pattern the pattern
 */
public record StringLikePredicate(Context subject, String pattern) implements StringPredicate {
}
