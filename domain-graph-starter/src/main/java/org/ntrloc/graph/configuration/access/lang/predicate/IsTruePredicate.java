package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;

public record IsTruePredicate(Context subject) implements BooleanPredicate {
}
