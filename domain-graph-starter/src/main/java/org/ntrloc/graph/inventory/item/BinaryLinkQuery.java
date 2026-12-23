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
 */
public record BinaryLinkQuery(Collection<UUID> itemIds, UUID perspectiveId, UUID linkTypeId, Condition filter, Sort sort,
                              @Nullable Integer limit) {

    public sealed interface Condition {
        enum All implements Condition { INSTANCE }

        record And(List<Condition> conditions) implements Condition {
            public And {
                conditions = List.copyOf(conditions);
            }
        }

        record Or(List<Condition> conditions) implements Condition {
            public Or {
                conditions = List.copyOf(conditions);
            }
        }

        record Not(Condition condition) implements Condition {}

        record PropertyExists(UUID propertyId) implements Condition {}

        record PropertyCompare(UUID propertyId, Comparison comparison, String value, ValueType type) implements Condition {}
    }

    /** By a link property (as its type), or (propertyId null) when the link was made; then by link id. */
    public record Sort(@Nullable UUID propertyId, ValueType type, boolean descending) {
        public static final Sort DEFAULT = new Sort(null, ValueType.TEXT, false);
    }
}
