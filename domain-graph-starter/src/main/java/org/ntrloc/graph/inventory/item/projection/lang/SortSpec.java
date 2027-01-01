/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Set;

/**
 * One key of a collection projection's order, typed like predicates and aggregates; keys after the first break ties, and
 * the item id breaks any left.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = SortSpec.ByProperty.class,  name = "PROPERTY"),
    @JsonSubTypes.Type(value = SortSpec.ByAggregate.class, name = "AGGREGATE"),
    @JsonSubTypes.Type(value = SortSpec.BySystem.class,    name = "SYSTEM")
})
public sealed interface SortSpec {

    /** What SYSTEM sorts by: fields every item has, whatever its type. */
    Set<String> SYSTEM_FIELDS = Set.of("itemId", "itemType", "createdDate", "createdBy", "updatedDate", "updatedBy", "visibilityState");

    /**
     * ASC or DESC; missing is ASC.
     *
     * @return the direction
     */
    @Nullable String direction();

    /**
     * Whether it sorts descending.
     *
     * @return whether DESC
     */
    default boolean descending() {
        return "DESC".equalsIgnoreCase(direction());
    }

    /**
     * By a property's value (by dot-path in a group).
     *
     * @param property the property
     * @param direction ASC or DESC
     */
    record ByProperty(String property, @Nullable String direction) implements SortSpec {}

    /**
     * By an aggregate the projection defines (its aggregates), by name.
     *
     * @param aggregate the aggregate's name
     * @param direction ASC or DESC
     */
    record ByAggregate(String aggregate, @Nullable String direction) implements SortSpec {}

    /**
     * By a field every item has (SYSTEM_FIELDS).
     *
     * @param field the field
     * @param direction ASC or DESC
     */
    record BySystem(String field, @Nullable String direction) implements SortSpec {}

    /**
     * An order by one field, a property's or a system field, as a single field and direction used to say it.
     *
     * @param field the field; null or blank for none
     * @param direction ASC or DESC
     * @return the order; null for none
     */
    static @Nullable List<SortSpec> byField(@Nullable String field, @Nullable String direction) {
        if (field == null || field.isBlank()) return null;
        return List.of(SYSTEM_FIELDS.contains(field) ? new BySystem(field, direction) : new ByProperty(field, direction));
    }
}
