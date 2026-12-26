/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.sql;

/** How a property's stored value is compared with a given one. */
public enum Comparison {
    /** Equal to the given value. */
    EQUALS,

    /** Not equal to the given value. */
    NOT_EQUALS,

    /** Less than the given value. */
    LESS_THAN,

    /** Less than or equal to the given value. */
    LESS_THAN_OR_EQUAL,

    /** Greater than the given value. */
    GREATER_THAN,

    /** Greater than or equal to the given value. */
    GREATER_THAN_OR_EQUAL,

    /** Matching the given SQL LIKE pattern, ignoring case. */
    LIKE_IGNORING_CASE
}
