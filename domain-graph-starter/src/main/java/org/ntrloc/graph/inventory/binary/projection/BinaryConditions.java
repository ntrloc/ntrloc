/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.projection;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Map;

import org.ntrloc.graph.inventory.binary.ExplicitBinaryProjection.Condition;
import org.ntrloc.graph.inventory.binary.ExplicitBinaryProjection.Sort;
import org.ntrloc.graph.inventory.binary.ExplicitBinaryProjection.SortKey;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryPropertyDefinition;
import org.ntrloc.graph.sql.Comparison;
import org.ntrloc.graph.sql.ValueType;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.inventory.lang.AndPredicate;
import org.ntrloc.graph.inventory.lang.LinkPredicate;
import org.ntrloc.graph.inventory.lang.LinkedItemPredicate;
import org.ntrloc.graph.inventory.lang.NotPredicate;
import org.ntrloc.graph.inventory.lang.OrPredicate;
import org.ntrloc.graph.inventory.lang.Predicate;
import org.ntrloc.graph.inventory.lang.PropertyExistencePredicate;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.ntrloc.graph.inventory.lang.StateValuePredicate;
import org.springframework.lang.Nullable;

/**
 * A binary projection's filter and sort, by property name, as the query's conditions and sort keys, by property id:
 * each name checked against the properties declared where the projection (or link level) is rooted, each value against
 * its property's type.
 */
final class BinaryConditions {

    private static final String CREATED_AT = "createdAt";

    private BinaryConditions() {
    }

    static Condition condition(@Nullable Predicate predicate, Map<String, BinaryPropertyDefinition> properties, String owner) {
        if (predicate == null) return Condition.All.INSTANCE;
        return switch (predicate) {
            case AndPredicate and -> new Condition.And(and.predicates().stream().map(p -> condition(p, properties, owner)).toList());
            case OrPredicate or -> new Condition.Or(or.predicates().stream().map(p -> condition(p, properties, owner)).toList());
            case NotPredicate not -> new Condition.Not(condition(not.predicate(), properties, owner));
            case PropertyExistencePredicate p -> new Condition.PropertyExists(property(properties, p.propertyName(), owner).id());
            case PropertyValuePredicate p -> {
                BinaryPropertyDefinition property = property(properties, p.propertyName(), owner);
                Comparison comparison = p.operator().comparison();
                ValueType type = comparison == Comparison.LIKE_IGNORING_CASE ? ValueType.TEXT : valueType(property.type());
                checkValue(p.value(), type, p.propertyName());
                yield new Condition.PropertyCompare(property.id(), comparison, p.value(), type);
            }
            case StateValuePredicate _ -> throw new IllegalArgumentException("Binaries have no states");
            case LinkPredicate _, LinkedItemPredicate _ -> throw new IllegalArgumentException("A binary's filter can't test item links");
        };
    }

    static Sort sort(@Nullable String field, @Nullable String direction, Map<String, BinaryPropertyDefinition> properties,
                             Sort otherwise, String owner) {
        boolean descending = "DESC".equalsIgnoreCase(direction);
        if (field == null) return descending ? new Sort(otherwise.key(), true) : otherwise;
        if (field.equals(CREATED_AT)) return new Sort(SortKey.Column.CREATED_AT, descending);
        BinaryPropertyDefinition property = property(properties, field, owner);
        return new Sort(new SortKey.Property(property.id(), valueType(property.type())), descending);
    }

    private static BinaryPropertyDefinition property(Map<String, BinaryPropertyDefinition> properties, String name, String owner) {
        BinaryPropertyDefinition property = properties.get(name);
        if (property == null) throw new IllegalArgumentException(capitalized(owner) + " has no property '" + name + "'");
        return property;
    }

    private static void checkValue(String value, ValueType type, String propertyName) {
        try {
            switch (type) {
                case TEXT -> { /* any text is valid */ }
                case INTEGER -> Long.parseLong(value);
                case DECIMAL -> Double.parseDouble(value);
                case DATE -> LocalDate.parse(value);
                case DATETIME -> OffsetDateTime.parse(value);
                case BOOLEAN -> {
                    if (!value.equals("true") && !value.equals("false")) throw new IllegalArgumentException();
                }
            }
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new IllegalArgumentException("'" + value + "' isn't a value '" + propertyName + "' can have (" + type + ")");
        }
    }

    private static ValueType valueType(PropertyType type) {
        return switch (type) {
            case STRING -> ValueType.TEXT;
            case INTEGER -> ValueType.INTEGER;
            case DECIMAL -> ValueType.DECIMAL;
            case DATE -> ValueType.DATE;
            case DATETIME -> ValueType.DATETIME;
            case BOOLEAN -> ValueType.BOOLEAN;
        };
    }

    private static String capitalized(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
