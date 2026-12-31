/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.sql;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * SQL over a register's {@code properties} document: JSONB keyed by property id, as both the item and the binary
 * registers store them. Each register compiles its own conditions and builds its own queries; this is the part they
 * share.
 */
public final class JsonbProperties {

    private JsonbProperties() {
    }

    /**
     * The property's stored value, as text: NULL when absent.
     *
     * @param propertiesColumn the JSONB column holding the properties, by property id
     * @param propertyId the property
     * @return the SQL expression
     */
    public static String text(String propertiesColumn, UUID propertyId) {
        return "(" + propertiesColumn + "::jsonb)->>'" + propertyId + "'";
    }

    /**
     * Whether the document has a value for the property.
     *
     * @param propertiesColumn the JSONB column holding the properties, by property id
     * @param propertyId the property
     * @return the SQL condition
     */
    public static SqlFragment exists(String propertiesColumn, UUID propertyId) {
        return new SqlFragment("jsonb_exists(" + propertiesColumn + "::jsonb, '" + propertyId + "')", Map.of());
    }

    /**
     * The property's stored value compared with {@code value}, bound as {@code param}, both as {@code type}: text, or
     * cast (so 9 is less than 10).
     *
     * @param propertiesColumn the JSONB column holding the properties, by property id
     * @param propertyId the property
     * @param comparison how the values are compared
     * @param param the name of the parameter {@code value} is bound as
     * @param value the value to compare with, as text
     * @param type the type both are compared as
     * @return the SQL condition, binding {@code param}
     */
    public static SqlFragment compare(String propertiesColumn, UUID propertyId, Comparison comparison, String param, String value,
                                      ValueType type) {
        String bound = bound(param, type);
        return new SqlFragment(cast(text(propertiesColumn, propertyId), type) + " " + sqlOperator(comparison) + " " + bound,
                Map.of(param, value));
    }

    /**
     * As {@link #compare}, where the property may be held as a list: then a list matches when any element does (for not
     * equals: when none equals), each element compared as {@code type} too.
     *
     * @param propertiesColumn the JSONB column holding the properties, by property id
     * @param propertyId the property
     * @param comparison how the values are compared
     * @param param the name of the parameter {@code value} is bound as
     * @param value the value to compare with, as text
     * @param type the type both are compared as
     * @return the SQL condition, binding {@code param}
     */
    public static SqlFragment compareMaybeList(String propertiesColumn, UUID propertyId, Comparison comparison, String param,
                                               String value, ValueType type) {
        String json = "(" + propertiesColumn + "::jsonb)->'" + propertyId + "'";
        String bound = bound(param, type);
        String elements = "EXISTS (SELECT 1 FROM jsonb_array_elements_text(" + json + ") e(v) WHERE " + cast("e.v", type) + " ";
        String inList = comparison == Comparison.NOT_EQUALS ? "NOT " + elements + "= " + bound + ")"
                : elements + sqlOperator(comparison) + " " + bound + ")";
        return new SqlFragment("CASE WHEN jsonb_typeof(" + json + ") = 'array' THEN " + inList
                + " ELSE " + cast(text(propertiesColumn, propertyId), type) + " " + sqlOperator(comparison) + " " + bound + " END",
                Map.of(param, value));
    }

    /** The parameter as the type it's compared as. */
    private static String bound(String param, ValueType type) {
        return type == ValueType.TEXT ? ":" + param : "CAST(:" + param + " AS " + sqlType(type) + ")";
    }

    /**
     * These joined with AND or OR. Empty: true for AND, false for OR, as in logic.
     *
     * @param parts the conditions to join
     * @param operator AND or OR
     * @param whenEmpty the SQL to use when there are no parts
     * @return the joined condition, binding every part's parameters
     */
    public static SqlFragment join(List<SqlFragment> parts, String operator, String whenEmpty) {
        if (parts.isEmpty()) return new SqlFragment(whenEmpty, Map.of());
        List<String> sql = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        for (SqlFragment part : parts) {
            sql.add(part.sql());
            params.putAll(part.params());
        }
        return new SqlFragment("(" + String.join(operator, sql) + ")", params);
    }

    /**
     * The SQL operator for a comparison.
     *
     * @param comparison the comparison
     * @return its operator
     */
    public static String sqlOperator(Comparison comparison) {
        return switch (comparison) {
            case EQUALS -> "=";
            case NOT_EQUALS -> "!=";
            case LESS_THAN -> "<";
            case LESS_THAN_OR_EQUAL -> "<=";
            case GREATER_THAN -> ">";
            case GREATER_THAN_OR_EQUAL -> ">=";
            case LIKE_IGNORING_CASE -> "ILIKE";
        };
    }

    /**
     * A text expression cast to a type, with an empty string as NULL so it doesn't fail the cast; unchanged for text.
     * ->> always yields text, so an INTEGER would sort "1", "10", "2" uncast.
     *
     * @param text the SQL text expression
     * @param type the type to cast to
     * @return the SQL expression
     */
    public static String cast(String text, ValueType type) {
        return type == ValueType.TEXT ? text : "NULLIF(" + text + ", '')::" + sqlType(type);
    }

    private static String sqlType(ValueType type) {
        return switch (type) {
            case TEXT -> "text";
            case INTEGER -> "bigint";
            case DECIMAL -> "double precision";
            case DATE -> "date";
            case DATETIME -> "timestamptz";
            case BOOLEAN -> "boolean";
        };
    }
}
