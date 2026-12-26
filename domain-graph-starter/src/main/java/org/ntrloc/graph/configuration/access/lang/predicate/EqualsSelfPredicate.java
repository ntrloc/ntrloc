/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;

/**
 * "self" as a comparand, not just a literal -- the one thing that let a reverse sub-traversal compare back against the
 * pipeline's own root entity from arbitrary depth.
 *
 * @param subject what it reads; inherited when absent
 */
public record EqualsSelfPredicate(Context subject) implements IdentityPredicate {
}
