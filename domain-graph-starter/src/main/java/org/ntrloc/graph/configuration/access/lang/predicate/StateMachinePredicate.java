/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

/** A test of an item's state in a state machine. */
public sealed interface StateMachinePredicate extends Predicate permits StateEqualsPredicate {
}
