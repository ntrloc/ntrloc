package org.ntrloc.graph.configuration.access.lang.predicate;

public record StringNotEqualsPredicate(Context subject, String value) implements StringPredicate {
}
