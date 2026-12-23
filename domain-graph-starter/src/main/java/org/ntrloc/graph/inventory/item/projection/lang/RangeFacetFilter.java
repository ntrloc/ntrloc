package org.ntrloc.graph.inventory.item.projection.lang;

import java.math.BigDecimal;

public record RangeFacetFilter(String field, BigDecimal from, BigDecimal to) implements FacetFilter {}
