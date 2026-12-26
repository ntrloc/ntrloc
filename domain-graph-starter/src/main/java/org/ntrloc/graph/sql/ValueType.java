/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.sql;

/** How a stored value compares: as text, or cast to one of these. */
public enum ValueType {
    /** Compared as text. */
    TEXT,

    /** Cast to a whole number. */
    INTEGER,

    /** Cast to a decimal number. */
    DECIMAL,

    /** Cast to a date. */
    DATE,

    /** Cast to a date and time. */
    DATETIME,

    /** Cast to true or false. */
    BOOLEAN
}
