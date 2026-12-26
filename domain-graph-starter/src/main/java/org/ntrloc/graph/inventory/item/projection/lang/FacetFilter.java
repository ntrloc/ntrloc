/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** A facet selection: items whose value for a property is among those chosen. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = TermsFacetFilter.class,     name = "TERMS"),
    @JsonSubTypes.Type(value = RangeFacetFilter.class,     name = "RANGE"),
    @JsonSubTypes.Type(value = DateRangeFacetFilter.class, name = "DATE_RANGE")
})
public sealed interface FacetFilter permits TermsFacetFilter, RangeFacetFilter, DateRangeFacetFilter {
    /**
     * The property, by name.
     *
     * @return the name
     */
    String field();
}
