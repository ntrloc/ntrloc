package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;

public record StringStartsWithPredicate(Context subject, String prefix) implements StringPredicate {
}
