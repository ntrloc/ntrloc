package org.ntrloc.graph.configuration.access.lang.predicate;

public record NumberListSizePredicate(Context subject, ComparisonOperator operator, int value, int valueTo) implements NumberListPredicate {
}
