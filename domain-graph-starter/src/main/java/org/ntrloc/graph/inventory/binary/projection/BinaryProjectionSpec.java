/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.projection;

import org.ntrloc.graph.inventory.lang.Predicate;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * A binary projection, by name: the binaries of one binary type (and its subtypes) or trait, among those it's scoped
 * to. Exactly one of {@code binaryTypeName} and {@code traitName} is set.
 *
 * @param properties    the properties to return, by path as {@link ProjectedBinary}'s {@code properties} nests them: a declared
 *                      property by name, a group whole ({@code extracted}), or a path in one ({@code extracted.exif.Make}).
 *                      Null: all of them.
 * @param filter        on known properties of the type or trait
 * @param sortField     a known property of the type or trait, or {@code createdAt}; null: by id
 * @param sortDirection {@code ASC} (the default) or {@code DESC}
 * @param links         the links to follow, by perspective name. Null: every link, one level, as item projections do.
 * @param binaryTypeName the binary type, by name
 * @param traitName the binary trait, by name
 * @param offset how many binaries to skip
 * @param limit how many to return
 */
public record BinaryProjectionSpec(@Nullable String binaryTypeName, @Nullable String traitName,
                                   @Nullable List<String> properties, @Nullable Predicate filter,
                                   @Nullable String sortField, @Nullable String sortDirection,
                                   @Nullable Integer offset, @Nullable Integer limit,
                                   @Nullable Map<String, BinaryBinaryLinkProjectionSpec> links) {

    /**
     * Every binary of this type in scope, with all its properties and every link, one level.
     *
     * @param binaryTypeName the binary type
     * @return the spec
     */
    public static BinaryProjectionSpec ofType(String binaryTypeName) {
        return new BinaryProjectionSpec(binaryTypeName, null, null, null, null, null, null, null, null);
    }
}
