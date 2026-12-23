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
 * structural revision holds, complete (docs/ntrloc-schema-evolution-plan.md step 2.1, decision 10).
 */
public record StructuralDefinitions(List<Property> properties) {

    /** One property as items are judged by it. allowedValues: its controlled list's values (PropertyValues.comparable), or null without one. */
    public record Property(UUID id, String name, PropertyType type, PropertyCardinality cardinality, PropertyUsage usage,
                           @Nullable UUID controlledListId, @Nullable List<String> allowedValues) {}

    /** Why an item's values don't meet these definitions, for one property; index: which element of a list value. */
    public record Problem(UUID propertyId, Kind kind, String message, @Nullable Integer index) {
        public Problem(UUID propertyId, Kind kind, String message) {
            this(propertyId, kind, message, null);
        }

        public Problem withMessage(String newMessage) {
            return new Problem(propertyId, kind, newMessage, index);
        }
    }

    public enum Kind { MISSING, NOT_IN_REVISION, WRONG_SHAPE, DUPLICATE, WRONG_TYPE, NOT_IN_LIST, CLEARED, FROZEN }

    public StructuralDefinitions {
        properties = List.copyOf(properties);
    }

    /**
     * Whether an item that met `earlier` might not meet these: the test for a new revision (decision 6). A new
     * required property; optional or required on create to required; any change of cardinality (stored values would have the wrong shape);
     * a controlled list where there was none, a different list, or one that lost values. Not: a new optional property,
     * a property removed (its values are ignored), a loosened rule, a rename, a description.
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
     * definitions; empty when it does. `currentNames`: every property that exists now, by id, with its name now (names
     * carry across revisions). A value for a property that exists now but isn't in these definitions is a problem; a
     * value for one that no longer exists is ignored.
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
     * What these definitions forbid of a write from `before` to `after`: clearing a value that can't be cleared once
     * set (the ratchet), and any change to a deprecated property's value (the freeze).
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
