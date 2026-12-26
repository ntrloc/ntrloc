/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

/** A link's own cardinality, read like any other fact -- no special per-instance firing semantics. */
public sealed interface LinkPredicate extends Predicate permits LinkIsPresentPredicate, LinkCountPredicate {
}
