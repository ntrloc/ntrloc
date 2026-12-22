package org.ntrloc.graph.configuration.access.lang.predicate;

public record NumberListMaxPredicate(Context subject, ComparisonOperator operator, Number value, Number valueTo) implements NumberListPredicate {
}
