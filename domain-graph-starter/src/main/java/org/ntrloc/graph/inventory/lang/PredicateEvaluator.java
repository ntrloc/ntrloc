/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.lang;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

/**
 * Evaluates a stored predicate against one loaded item, in memory: a transition's guard at execution time. Guards name
 * only properties and states, never links.
 */
public final class PredicateEvaluator {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private PredicateEvaluator() {
    }

    /**
     * Deserialize a stored guard JSON node into a Predicate (the sealed interface carries its own @JsonSubTypes).
     *
     * @param guard the stored guard
     * @return the predicate
     */
    public static Predicate fromJson(JsonNode guard) {
        return MAPPER.treeToValue(guard, Predicate.class);
    }

    /**
     * Whether an item satisfies the predicate.
     *
     * @param propsByName             the item's projected property values, keyed by property name
     * @param currentStateByMachineName state-machine name -> the item's current state name in it
     * @param predicate the predicate
     * @return whether the item satisfies it
     */
    public static boolean evaluate(Predicate predicate, Map<String, Object> propsByName,
                                    Map<String, String> currentStateByMachineName) {
        return switch (predicate) {
            case AndPredicate p -> p.predicates().stream().allMatch(c -> evaluate(c, propsByName, currentStateByMachineName));
            case OrPredicate p -> p.predicates().stream().anyMatch(c -> evaluate(c, propsByName, currentStateByMachineName));
            case NotPredicate p -> !evaluate(p.predicate(), propsByName, currentStateByMachineName);
            case PropertyExistencePredicate p -> propsByName.get(p.propertyName()) != null;
            case StateValuePredicate p -> p.stateName().equals(currentStateByMachineName.get(p.stateMachineName()));
            case PropertyValuePredicate p -> {
                Object actual = propsByName.get(p.propertyName());
                yield actual != null && compare(actual, p.operator(), p.value());
            }
            case LinkPredicate _, LinkedItemPredicate _ -> throw new IllegalArgumentException("A guard can't test links");
        };
    }

    /** A value held as a list matches when any element does; not equals, when none equals. */
    private static boolean compare(Object actual, Operator op, String expected) {
        if (actual instanceof java.util.List<?> list) {
            if (op == Operator.NOT_EQUALS) return list.stream().noneMatch(v -> v != null && compareOne(v, Operator.EQUALS, expected));
            return list.stream().anyMatch(v -> v != null && compareOne(v, op, expected));
        }
        return compareOne(actual, op, expected);
    }

    private static boolean compareOne(Object actual, Operator op, String expected) {
        String actualStr = String.valueOf(actual);
        if (op == Operator.EQUALS) return actualStr.equals(expected);
        if (op == Operator.NOT_EQUALS) return !actualStr.equals(expected);
        if (op == Operator.LIKE) return actualStr.toLowerCase().contains(unwrapLike(expected).toLowerCase());

        Double a = parseNumber(actualStr);
        Double b = parseNumber(expected);
        int cmp = (a != null && b != null) ? Double.compare(a, b) : actualStr.compareTo(expected);
        switch (op) {
            case LESS_THAN: return cmp < 0;
            case LESS_THAN_OR_EQUAL: return cmp <= 0;
            case GREATER_THAN: return cmp > 0;
            case GREATER_THAN_OR_EQUAL: return cmp >= 0;
            default: throw new IllegalArgumentException("Unsupported operator: " + op);
        }
    }

    private static Double parseNumber(String s) {
        try {
            return Double.valueOf(s);
        } catch (NumberFormatException _) {
            return null;
        }
    }

    // A guard-author's LIKE pattern is compared here as a plain case-insensitive substring match;
    // strip the SQL wildcards so "%term%" behaves as expected.
    private static String unwrapLike(String pattern) {
        String p = pattern;
        if (p.startsWith("%")) p = p.substring(1);
        if (p.endsWith("%")) p = p.substring(0, p.length() - 1);
        return p;
    }
}
