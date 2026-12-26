/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.ntrloc.graph.configuration.schema.PropertyType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

/** Whether a stored or submitted value fits a property type. */
public final class PropertyValues {

    private PropertyValues() {}

    /**
     * Whether a value, as it arrived from JSON, is of this type.
     *
     * @param type the type
     * @param value the value
     * @return whether it is
     */
    public static boolean matches(PropertyType type, Object value) {
        return switch (type) {
            case STRING -> value instanceof String;
            case INTEGER -> value instanceof Integer || value instanceof Long;
            case DECIMAL -> value instanceof Double || value instanceof Integer || value instanceof Long || value instanceof BigDecimal;
            case BOOLEAN -> value instanceof Boolean;
            case DATE -> value instanceof String s && isDate(s);
            case DATETIME -> value instanceof String s && isDateTime(s);
        };
    }

    /**
     * A value of this type as a controlled list's allowed values are compared: by value (1, 1.0 and 1L alike; one instant however written).
     *
     * @param type the type
     * @param value the value
     * @return the value's comparable text
     */
    public static String comparable(PropertyType type, Object value) {
        try {
            return switch (type) {
                case INTEGER, DECIMAL -> new BigDecimal(String.valueOf(value)).stripTrailingZeros().toPlainString();
                case DATETIME -> value instanceof OffsetDateTime t ? t.toInstant().toString() : instant(String.valueOf(value));
                default -> String.valueOf(value);
            };
        } catch (NumberFormatException | DateTimeParseException _) {
            return String.valueOf(value);
        }
    }

    private static String instant(String s) {
        try {
            return OffsetDateTime.parse(s).toInstant().toString();
        } catch (DateTimeParseException _) {
            return Instant.parse(s).toString();
        }
    }

    private static boolean isDate(String s) {
        try {
            LocalDate.parse(s);
            return true;
        } catch (DateTimeParseException _) {
            return false;
        }
    }

    private static boolean isDateTime(String s) {
        try {
            OffsetDateTime.parse(s);
            return true;
        } catch (DateTimeParseException _) {
            try {
                Instant.parse(s);
                return true;
            } catch (DateTimeParseException _) {
                return false;
            }
        }
    }
}
