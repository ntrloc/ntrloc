/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import org.ntrloc.graph.configuration.schema.type.PropertyValues;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.springframework.lang.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * An item type's or trait's property definitions as items are judged by them, inherited ones included: what a
 * structural revision holds, complete.
 *
 * @param properties the properties
 */
public record StructuralDefinitions(List<Property> properties) {

    /**
     * One property as items are judged by it. allowedValues: its controlled list's values (PropertyValues.comparable), or null without one.
     *
     * @param id the property
     * @param name its name
     * @param type its type
     * @param cardinality its cardinality
     * @param usage its usage
     * @param controlledListId its controlled list, if any
     * @param allowedValues the list's values (PropertyValues.comparable); null without one
     */
    public record Property(UUID id, String name, PropertyType type, PropertyCardinality cardinality, PropertyUsage usage,
                           @Nullable UUID controlledListId, @Nullable List<String> allowedValues) {}

    /**
     * Why an item's values don't meet these definitions, for one property; index: which element of a list value.
     *
     * @param propertyId the property
     * @param kind what kind of problem
     * @param message what's wrong, in words
     * @param index for a list value, which element
     */
    public record Problem(UUID propertyId, Kind kind, String message, @Nullable Integer index) {
        /**
         * A problem with the value as a whole.
         *
         * @param propertyId the property
         * @param kind what kind of problem
         * @param message what's wrong, in words
         */
        public Problem(UUID propertyId, Kind kind, String message) {
            this(propertyId, kind, message, null);
        }

        /**
         * The same problem, in other words.
         *
         * @param newMessage the words
         * @return the problem
         */
        public Problem withMessage(String newMessage) {
            return new Problem(propertyId, kind, newMessage, index);
        }
    }

    /** What kind of problem. */
    public enum Kind {
        /** A required property has no value. */
        MISSING,

        /** A value for a property the revision doesn't have. */
        NOT_IN_REVISION,

        /** A single value where a list is taken, or the reverse. */
        WRONG_SHAPE,

        /** The same value twice in a set. */
        DUPLICATE,

        /** A value of the wrong type. */
        WRONG_TYPE,

        /** A value that isn't in the property's controlled list. */
        NOT_IN_LIST,

        /** A required-on-create property cleared once set. */
        CLEARED,

        /** A deprecated property set or changed. */
        FROZEN
    }

    /** Copies the properties. */
    public StructuralDefinitions {
        properties = List.copyOf(properties);
    }

    /**
     * Whether an item that met {@code earlier} might not meet these: the test for a new revision. A new
     * required property; optional or required on create to required; any change of cardinality (stored values would have the wrong shape);
     * a controlled list where there was none, a different list, or one that lost values. Not: a new optional property,
     * a property removed (its values are ignored), a loosened rule, a rename, a description.
     *
     * @param earlier the earlier definitions
     * @return whether these tighten them
     */
    public boolean tightens(StructuralDefinitions earlier) {
        Map<UUID, Property> before = byId(earlier);
        for (Property now : properties) {
            Property was = before.get(now.id());
            if (was == null ? now.usage() == PropertyUsage.REQUIRED : tightens(was, now)) return true;
        }
        return false;
    }

    private static boolean tightens(Property was, Property now) {
        if (was.usage() != PropertyUsage.REQUIRED && now.usage() == PropertyUsage.REQUIRED) return true;
        if (was.cardinality() != now.cardinality() || was.type() != now.type()) return true;
        if (now.allowedValues() == null) return false;
        if (was.allowedValues() == null || !now.controlledListId().equals(was.controlledListId())) return true;
        return !new HashSet<>(now.allowedValues()).containsAll(was.allowedValues());
    }

    /**
     * Everything that keeps an item with these values (by property id; null or absent means unset) from meeting these
     * definitions; empty when it does. {@code currentNames}: every property that exists now, by id, with its name now (names
     * carry across revisions). A value for a property that exists now but isn't in these definitions is a problem; a
     * value for one that no longer exists is ignored.
     *
     * @param values the item's values, by property id
     * @param currentNames every property that exists now, by id, with its name now
     * @return the problems
     */
    public List<Problem> problems(Map<UUID, Object> values, Map<UUID, String> currentNames) {
        Map<UUID, Property> mine = byId(this);
        List<Problem> problems = new ArrayList<>();
        values.forEach((id, value) -> {
            if (value != null && !mine.containsKey(id) && currentNames.containsKey(id)) {
                problems.add(new Problem(id, Kind.NOT_IN_REVISION, quoted(currentNames, id, null) + " isn't part of this revision"));
            }
        });
        for (Property p : properties) {
            String name = quoted(currentNames, p.id(), p.name());
            Object value = values.get(p.id());
            if (value == null) {
                if (p.usage() == PropertyUsage.REQUIRED) problems.add(new Problem(p.id(), Kind.MISSING, name + " is required"));
                continue;
            }
            problems.addAll(valueProblems(p, name, value));
        }
        return problems;
    }

    /**
     * What these definitions forbid of a write from {@code before} to {@code after}: clearing a value that can't be cleared once
     * set (the ratchet), and any change to a deprecated property's value (the freeze).
     *
     * @param before the values before the write
     * @param after the values after it
     * @param currentNames every property that exists now, by id, with its name now
     * @return the problems
     */
    public List<Problem> writeProblems(Map<UUID, Object> before, Map<UUID, Object> after, Map<UUID, String> currentNames) {
        List<Problem> problems = new ArrayList<>();
        for (Property p : properties) {
            Object was = before.get(p.id());
            Object now = after.get(p.id());
            String name = quoted(currentNames, p.id(), p.name());
            if (p.usage() == PropertyUsage.REQUIRED_ON_CREATE && was != null && now == null) {
                problems.add(new Problem(p.id(), Kind.CLEARED, name + " can't be cleared once set"));
            } else if (p.usage() == PropertyUsage.DEPRECATED && !Objects.equals(was, now)) {
                problems.add(new Problem(p.id(), Kind.FROZEN, name + " is deprecated and can't be changed"));
            }
        }
        return problems;
    }

    private static List<Problem> valueProblems(Property p, String name, Object value) {
        boolean single = p.cardinality() == PropertyCardinality.SINGLE;
        if (single == value instanceof List<?>) {
            return List.of(new Problem(p.id(), Kind.WRONG_SHAPE, name + (single ? " takes a single value" : " takes a list of values")));
        }
        List<?> elements = single ? List.of(value) : (List<?>) value;
        if (p.cardinality() == PropertyCardinality.SET && new HashSet<>(elements).size() < elements.size()) {
            return List.of(new Problem(p.id(), Kind.DUPLICATE, name + " can't hold the same value twice"));
        }
        Set<String> allowed = p.allowedValues() == null ? null : Set.copyOf(p.allowedValues());
        List<Problem> problems = new ArrayList<>();
        for (int i = 0; i < elements.size(); i++) {
            Object element = elements.get(i);
            Integer index = single ? null : i;
            if (!PropertyValues.matches(p.type(), element)) {
                problems.add(new Problem(p.id(), Kind.WRONG_TYPE, name + " takes " + p.type() + " values", index));
            } else if (allowed != null && !allowed.contains(PropertyValues.comparable(p.type(), element))) {
                problems.add(new Problem(p.id(), Kind.NOT_IN_LIST, name + " can't be " + element + ": it isn't in its controlled list", index));
            }
        }
        return problems;
    }

    private static String quoted(Map<UUID, String> currentNames, UUID id, @Nullable String fallback) {
        return "'" + currentNames.getOrDefault(id, fallback) + "'";
    }

    private static Map<UUID, Property> byId(StructuralDefinitions definitions) {
        return definitions.properties().stream().collect(Collectors.toMap(Property::id, Function.identity()));
    }
}
