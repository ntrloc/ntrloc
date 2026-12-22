package org.ntrloc.graph.configuration.access.lang.predicate;

import java.time.Instant;

public record DateListMinPredicate(Context subject, DateComparisonOperator operator, Instant value, Instant valueTo) implements DateListPredicate {
}
