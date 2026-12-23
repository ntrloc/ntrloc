package org.ntrloc.graph.inventory.lang;

public record PropertyValuePredicate(String propertyName, Operator operator, String value) implements Predicate {}
