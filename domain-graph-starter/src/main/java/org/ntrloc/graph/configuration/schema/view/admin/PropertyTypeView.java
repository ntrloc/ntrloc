package org.ntrloc.graph.configuration.schema.view.admin;

import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;

import java.util.Set;

public record PropertyTypeView(PropertyType type, Set<PropertyCardinality> validCardinalities) {
}
