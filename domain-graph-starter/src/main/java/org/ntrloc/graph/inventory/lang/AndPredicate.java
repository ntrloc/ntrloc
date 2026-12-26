/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.lang;

import java.util.List;

/**
 * Every predicate holds.
 *
 * @param predicates the predicates
 */
public record AndPredicate(List<Predicate> predicates) implements Predicate {}
