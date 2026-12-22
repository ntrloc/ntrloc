package org.ntrloc.graph.inventory.lang;

import java.util.List;

public record OrPredicate(List<Predicate> predicates) implements Predicate {}
