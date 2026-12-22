package org.ntrloc.graph.configuration.access.lang.predicate;

import java.time.Instant;

public record DateListMaxPredicate(Context subject, DateComparisonOperator operator, Instant value, Instant valueTo) implements DateListPredicate {
}
