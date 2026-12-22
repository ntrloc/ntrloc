package org.ntrloc.graph.inventory.lang;

import java.util.List;

public record AndPredicate(List<Predicate> predicates) implements Predicate {}
