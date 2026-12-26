/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;

/**
 * There is a link.
 *
 * @param subject what it reads; inherited when absent
 */
public record LinkIsPresentPredicate(Context subject) implements LinkPredicate {
}
