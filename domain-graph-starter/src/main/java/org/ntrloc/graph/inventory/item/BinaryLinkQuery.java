/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import org.ntrloc.graph.sql.Comparison;
import org.ntrloc.graph.sql.ValueType;
import org.springframework.lang.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * The binary links some items hold through one perspective, as a projection asks for them: those meeting the filter (on
 * the link's properties, by id), in its order, at most limit per item (null: all).
 *
 * @param itemIds the items
 * @param perspectiveId the perspective
 * @param linkTypeId its link type
 * @param filter which links, on their properties
 * @param sort their order
 * @param limit at most this many per item; null for all
 */
public record BinaryLinkQuery(Collection<UUID> itemIds, UUID perspectiveId, UUID linkTypeId, Condition filter, Sort sort,
                              @Nullable Integer limit) {

    /** A condition over a binary link's properties. */
    public sealed interface Condition {
        /** Every link. */
        enum All implements Condition {
            /** The one instance. */
            INSTANCE
        }

        /**
         * Every condition holds.
         *
         * @param conditions the conditions
         */
        record And(List<Condition> conditions) implements Condition {
            /** Copies the conditions. */
            public And {
                conditions = List.copyOf(conditions);
            }
        }

        /**
         * Any condition holds.
         *
         * @param conditions the conditions
         */
        record Or(List<Condition> conditions) implements Condition {
            /** Copies the conditions. */
            public Or {
                conditions = List.copyOf(conditions);
            }
        }

        /**
         * The condition doesn't hold.
         *
         * @param condition the condition
         */
        record Not(Condition condition) implements Condition {}

        /**
         * The property has a value.
         *
         * @param propertyId the property
         */
        record PropertyExists(UUID propertyId) implements Condition {}

        /**
         * The property's value compared with a given one.
         *
         * @param propertyId the property
         * @param comparison how they're compared
         * @param value the value, as text
         * @param type what both are compared as
         */
        record PropertyCompare(UUID propertyId, Comparison comparison, String value, ValueType type) implements Condition {}
    }

    /**
     * By a link property (as its type), or (propertyId null) when the link was made; then by link id.
     *
     * @param propertyId the property; null for when the link was made
     * @param type what the property is compared as
     * @param descending whether in descending order
     */
    public record Sort(@Nullable UUID propertyId, ValueType type, boolean descending) {
        public static final Sort DEFAULT = new Sort(null, ValueType.TEXT, false);
    }
}
