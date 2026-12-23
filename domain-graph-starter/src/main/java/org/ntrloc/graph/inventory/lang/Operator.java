/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.lang;

import org.ntrloc.graph.sql.Comparison;

public enum Operator {
    EQUALS,
    NOT_EQUALS,
    LESS_THAN,
    LESS_THAN_OR_EQUAL,
    GREATER_THAN,
    GREATER_THAN_OR_EQUAL,
    LIKE;

    /** How a register compares with this operator. LIKE ignores case. */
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
