package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;

public record ExistsPredicate(Context subject) implements PresencePredicate {
}
