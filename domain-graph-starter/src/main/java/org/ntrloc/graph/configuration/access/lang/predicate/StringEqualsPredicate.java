package org.ntrloc.graph.configuration.access.lang.predicate;

public record StringEqualsPredicate(Context subject, String value) implements StringPredicate {
}
