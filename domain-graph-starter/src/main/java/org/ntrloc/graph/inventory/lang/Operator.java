/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.lang;

import org.ntrloc.graph.sql.Comparison;

/** How a property's value is compared, in a guard or a search. */
public enum Operator {
    /** Equal to the value. */
    EQUALS,

    /** Not equal to the value. */
    NOT_EQUALS,

    /** Less than the value. */
    LESS_THAN,

    /** Less than or equal to the value. */
    LESS_THAN_OR_EQUAL,

    /** Greater than the value. */
    GREATER_THAN,

    /** Greater than or equal to the value. */
    GREATER_THAN_OR_EQUAL,

    /** Matching the value as a pattern, ignoring case. */
    LIKE;

    /**
     * How a register compares with this operator. LIKE ignores case.
     *
     * @return the register's comparison
     */
    public Comparison comparison() {
        return switch (this) {
            case EQUALS -> Comparison.EQUALS;
            case NOT_EQUALS -> Comparison.NOT_EQUALS;
            case LESS_THAN -> Comparison.LESS_THAN;
            case LESS_THAN_OR_EQUAL -> Comparison.LESS_THAN_OR_EQUAL;
            case GREATER_THAN -> Comparison.GREATER_THAN;
            case GREATER_THAN_OR_EQUAL -> Comparison.GREATER_THAN_OR_EQUAL;
            case LIKE -> Comparison.LIKE_IGNORING_CASE;
        };
    }
}
