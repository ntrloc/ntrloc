package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;

public record StringNotEqualsPredicate(Context subject, String value) implements StringPredicate {
}
