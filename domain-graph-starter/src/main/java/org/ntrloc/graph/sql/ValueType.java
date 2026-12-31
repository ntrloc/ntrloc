/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.sql;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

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
    BOOLEAN;

    /**
     * Whether text, as a criterion gives it, is a value of this type: what the database can cast it to.
     *
     * @param text the text
     * @return whether it's one
     */
    public boolean accepts(String text) {
        try {
            switch (this) {
                case TEXT -> {
                    // Any text is text.
                }
                case INTEGER -> Long.parseLong(text.trim());
                case DECIMAL -> Double.parseDouble(text.trim());
                case DATE -> LocalDate.parse(text.trim());
                case DATETIME -> OffsetDateTime.parse(text.trim());
                case BOOLEAN -> {
                    if (!text.trim().equalsIgnoreCase("true") && !text.trim().equalsIgnoreCase("false")) return false;
                }
            }
            return true;
        } catch (NumberFormatException | DateTimeParseException e) {
            return false;
        }
    }
}
