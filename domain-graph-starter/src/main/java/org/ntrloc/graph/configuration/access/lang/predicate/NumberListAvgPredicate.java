package org.ntrloc.graph.configuration.access.lang.predicate;

public record NumberListAvgPredicate(Context subject, ComparisonOperator operator, Number value, Number valueTo) implements NumberListPredicate {
}
