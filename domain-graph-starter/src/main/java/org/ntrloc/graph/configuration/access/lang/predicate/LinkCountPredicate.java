package org.ntrloc.graph.configuration.access.lang.predicate;

public record LinkCountPredicate(Context subject, ComparisonOperator operator, int value, int valueTo) implements LinkPredicate {
}
