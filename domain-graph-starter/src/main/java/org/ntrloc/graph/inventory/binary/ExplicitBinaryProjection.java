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
 */
public record ExplicitBinaryProjection(Set<UUID> binaryTypeIds, Set<UUID> scope, Condition filter, Sort sort, Page page,
                                List<LinkLevel> links) {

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
     */
    public record LinkLevel(String name, UUID perspectiveId, UUID linkTypeId, Condition filter, Sort sort, @Nullable Integer limit,
                     List<LinkLevel> nested) {

        public LinkLevel {
            nested = List.copyOf(nested);
        }
    }

    public sealed interface Condition {
        enum All implements Condition { INSTANCE }

        record And(List<Condition> conditions) implements Condition {
            public And { conditions = List.copyOf(conditions); }
        }

        record Or(List<Condition> conditions) implements Condition {
            public Or { conditions = List.copyOf(conditions); }
        }

        record Not(Condition condition) implements Condition {}

        record PropertyExists(UUID propertyId) implements Condition {}

        /** The property's stored value compared with {@code value}, both as {@code type}. */
        record PropertyCompare(UUID propertyId, Comparison comparison, String value, ValueType type) implements Condition {}
    }

    /** Records in order of {@code key}, nulls last, ties broken by id. */
    public record Sort(SortKey key, boolean descending) {
        public static final Sort DEFAULT = new Sort(SortKey.Column.ID, false);
    }

    public sealed interface SortKey {
        enum Column implements SortKey { ID, CREATED_AT }

        record Property(UUID propertyId, ValueType type) implements SortKey {}
    }
}
