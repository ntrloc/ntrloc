package org.ntrloc.graph.db.partition.binary;

import org.ntrloc.graph.projection.Predicate;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * Following one perspective, with its own controls: keyframes sorted by {@code offsetMs}, the first five, those
 * between 10 and 20 seconds (docs/ntrloc-binary-space-plan.md §5.2).
 *
 * @param filter        on the link's properties
 * @param sortField     a link property, or {@code createdAt}; null: in the order the links were made
 * @param limit         at most this many links from each binary; null: all
 * @param properties    the properties of the binaries at the other end, as {@link BinaryProjectionSpec#properties}
 * @param links         the links to follow from those binaries; null: none
 */
public record BinaryLinkProjectionSpec(@Nullable Predicate filter, @Nullable String sortField, @Nullable String sortDirection,
                                       @Nullable Integer limit, @Nullable List<String> properties,
                                       @Nullable Map<String, BinaryLinkProjectionSpec> links) {

    public static final BinaryLinkProjectionSpec ALL = new BinaryLinkProjectionSpec(null, null, null, null, null, null);
}
