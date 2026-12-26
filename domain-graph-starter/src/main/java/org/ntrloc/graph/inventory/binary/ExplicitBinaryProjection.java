/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.ntrloc.graph.sql.Comparison;
import org.ntrloc.graph.sql.Page;
import org.ntrloc.graph.sql.ValueType;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A binary projection resolved against the binary schema: every name is an id, and every request error has been
 * raised. {@link BinaryQueryExecutor} compiles it to SQL and trusts it as given. Mirrors the item side's
 * ExplicitProjection.
 *
 * @param binaryTypeIds the binary types whose tables are read
 * @param scope         the only binaries that may be returned at the top level
 * @param filter        which binaries match, over their known properties
 * @param links         the links to follow from each binary returned
 * @param sort the order of the top-level binaries
 * @param page which of them to return
 */
public record ExplicitBinaryProjection(Set<UUID> binaryTypeIds, Set<UUID> scope, Condition filter, Sort sort, Page page,
                                List<LinkLevel> links) {

    /** Copies the sets and lists. */
    public ExplicitBinaryProjection {
        binaryTypeIds = Set.copyOf(binaryTypeIds);
        scope = Set.copyOf(scope);
        links = List.copyOf(links);
    }

    /**
     * Following one perspective from each binary: its links, matching {@code filter} over the link's properties, in
     * {@code sort} order, at most {@code limit} from each binary; then {@code nested} from the binaries they lead to.
     * Results are keyed by {@code name}: binaries of different types can see the same name through different
     * perspectives.
     *
     * @param name what the results are keyed by
     * @param perspectiveId the perspective followed
     * @param linkTypeId its link type
     * @param filter which links, over their properties
     * @param sort the links' order
     * @param limit at most this many from each binary; null for all
     * @param nested what to follow from the binaries they lead to
     */
    public record LinkLevel(String name, UUID perspectiveId, UUID linkTypeId, Condition filter, Sort sort, @Nullable Integer limit,
                     List<LinkLevel> nested) {

        /** Copies the nested levels. */
        public LinkLevel {
            nested = List.copyOf(nested);
        }
    }

    /** A condition over a binary's or a link's properties. */
    public sealed interface Condition {
        /** Every binary. */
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
            public And { conditions = List.copyOf(conditions); }
        }

        /**
         * Any condition holds.
         *
         * @param conditions the conditions
         */
        record Or(List<Condition> conditions) implements Condition {
            /** Copies the conditions. */
            public Or { conditions = List.copyOf(conditions); }
        }

        /**
         * The condition doesn't hold.
         *
         * @param condition the condition
         */
        record Not(Condition condition) implements Condition {}

        /**
         * The property has a stored value.
         *
         * @param propertyId the property
         */
        record PropertyExists(UUID propertyId) implements Condition {}

        /**
         * The property's stored value compared with {@code value}, both as {@code type}.
         *
         * @param propertyId the property
         * @param comparison how the values are compared
         * @param value the value, as text
         * @param type what both are compared as
         */
        record PropertyCompare(UUID propertyId, Comparison comparison, String value, ValueType type) implements Condition {}
    }

    /**
     * Records in order of {@code key}, nulls last, ties broken by id.
     *
     * @param key what to sort by
     * @param descending whether in descending order
     */
    public record Sort(SortKey key, boolean descending) {
        public static final Sort DEFAULT = new Sort(SortKey.Column.ID, false);
    }

    /** What records are sorted by. */
    public sealed interface SortKey {
        /** A column to sort by. */
        enum Column implements SortKey {
            /** The binary's id. */
            ID,

            /** When it was stored. */
            CREATED_AT
        }

        /**
         * A property's stored value.
         *
         * @param propertyId the property
         * @param type what it's compared as
         */
        record Property(UUID propertyId, ValueType type) implements SortKey {}
    }
}
