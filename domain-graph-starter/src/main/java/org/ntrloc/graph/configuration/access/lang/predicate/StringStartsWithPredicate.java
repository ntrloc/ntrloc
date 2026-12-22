package org.ntrloc.graph.configuration.access.lang.predicate;

public record StringStartsWithPredicate(Context subject, String prefix) implements StringPredicate {
}
