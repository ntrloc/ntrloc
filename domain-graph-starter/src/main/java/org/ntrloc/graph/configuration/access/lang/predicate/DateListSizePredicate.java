package org.ntrloc.graph.configuration.access.lang.predicate;

public record DateListSizePredicate(Context subject, ComparisonOperator operator, int value, int valueTo) implements DateListPredicate {
}
