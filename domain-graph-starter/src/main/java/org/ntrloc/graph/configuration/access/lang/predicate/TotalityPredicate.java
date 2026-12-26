/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;
import org.ntrloc.graph.configuration.access.lang.Quantity;
import java.util.List;

/**
 * Whether all, any or none of its sub-predicates hold, evaluated in order and stopping once it's decided. One is
 * allowed: that's how a group starts in the editor.
 */
public record TotalityPredicate(Context subject, Quantity quantity, List<Predicate> subPredicates) implements Predicate {

    public TotalityPredicate {
        if (quantity == null) throw new IllegalArgumentException("TotalityPredicate requires a quantity");
        if (subPredicates == null || subPredicates.isEmpty()) {
            throw new IllegalArgumentException("TotalityPredicate requires at least 1 sub-predicate");
        }
        subPredicates = List.copyOf(subPredicates);
    }
}
