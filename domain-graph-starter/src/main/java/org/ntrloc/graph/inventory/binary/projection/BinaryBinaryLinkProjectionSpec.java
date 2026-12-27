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
 * Following one perspective, with its own controls: keyframes sorted by {@code offsetMs}, the first five, those between
 * 10 and 20 seconds.
 *
 * @param filter        on the link's properties
 * @param sortField     a link property, or {@code createdAt}; null: in the order the links were made
 * @param limit         at most this many links from each binary; null: all
 * @param properties    the properties of the binaries at the other end, as {@link BinaryProjectionSpec}'s {@code properties}
 * @param links         the links to follow from those binaries; null: none
 * @param sortDirection ASC or DESC; null for ascending
 */
public record BinaryBinaryLinkProjectionSpec(@Nullable Predicate filter, @Nullable String sortField, @Nullable String sortDirection,
                                       @Nullable Integer limit, @Nullable List<String> properties,
                                       @Nullable Map<String, BinaryBinaryLinkProjectionSpec> links) {

    public static final BinaryBinaryLinkProjectionSpec ALL = new BinaryBinaryLinkProjectionSpec(null, null, null, null, null, null);
}
