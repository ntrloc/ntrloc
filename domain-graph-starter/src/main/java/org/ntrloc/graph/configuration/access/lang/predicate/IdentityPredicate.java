/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

/**
 * A comparison with an item already reached rather than a literal: so far, only the pipeline's own item
 * (EqualsSelfPredicate).
 */
public sealed interface IdentityPredicate extends Predicate permits EqualsSelfPredicate {
}
