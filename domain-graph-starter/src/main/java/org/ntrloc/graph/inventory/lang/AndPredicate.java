/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.lang;

import java.util.List;

public record AndPredicate(List<Predicate> predicates) implements Predicate {}
