/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.ntrloc.graph.inventory.lang.Predicate;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

public record CollectionProjectionSpec(
        String itemTypeName,
        // Instead of itemTypeName: every item type implementing this trait, through its supertypes too.
        @Nullable String traitName,
        @Nullable String sortField,
        @Nullable String sortDirection,
        @Nullable Predicate filter,
        @Nullable List<String> facets,
        @Nullable List<FacetFilter> facetFilters,
        // State machines to facet by current state. Unlike facets, empty means none: each costs a query.
        @Nullable List<String> stateMachineFacets,
        // A missing limit gets the default page size, and any limit is capped; a missing or negative offset is 0.
        @Nullable Integer offset,
        @Nullable Integer limit,
        // null -- today's plain single-hop link behavior, unchanged. Non-null -- only the named
        // perspectives, recursing into whichever entries carry their own nested links. See
        // LinkProjectionSpec.
        @Nullable Map<String, LinkProjectionSpec> links,
        // See ProjectionSpec's own comment -- null returns every property (unchanged); non-null,
        // even empty, returns only these. Top-level only; see ProjectionSpec's own comment.
        @Nullable List<String> properties,
        // See ProjectionSpec's own comment -- both default to false (null) rather than true.
        @Nullable Boolean includePermissions,
        @Nullable Boolean includeStates,
        // Only items in at least one of these categories (by name), of those the caller can read. A name no
        // category has matches nothing. Null: no such restriction.
        @Nullable List<String> categories,
        // See ProjectionSpec's own comment.
        @Nullable Boolean includeDisplayBinary,
        // The binaries each item holds, by binary link name. Null: every binary link, one hop
        // (ItemBinaryLinkProjectionSpec.ALL); non-null, only these.
        @Nullable Map<String, ItemBinaryLinkProjectionSpec> binaries
) implements ProjectionSpec {

    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable List<String> properties, @Nullable Boolean includePermissions, @Nullable Boolean includeStates,
            @Nullable List<String> categories, @Nullable Boolean includeDisplayBinary) {
        this(itemTypeName, traitName, sortField, sortDirection, filter, facets, facetFilters, stateMachineFacets, offset, limit, links,
                properties, includePermissions, includeStates, categories, includeDisplayBinary, null);
    }
    /** The canonical shape before includeDisplayBinary was added: none is returned. */
    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable List<String> properties, @Nullable Boolean includePermissions, @Nullable Boolean includeStates,
            @Nullable List<String> categories) {
        this(itemTypeName, traitName, sortField, sortDirection, filter, facets, facetFilters, stateMachineFacets, offset, limit, links,
                properties, includePermissions, includeStates, categories, null);
    }

    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable List<String> properties, @Nullable Boolean includePermissions, @Nullable Boolean includeStates) {
        this(itemTypeName, traitName, sortField, sortDirection, filter, facets, facetFilters, stateMachineFacets, offset, limit, links,
                properties, includePermissions, includeStates, null);
    }

    /**
     * Preserves every existing 13-arg call site (this was the canonical constructor before properties was added) --
     * defaults to null (every property, unchanged).
     */
    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable Boolean includePermissions, @Nullable Boolean includeStates) {
        this(itemTypeName, traitName, sortField, sortDirection, filter, facets, facetFilters, stateMachineFacets, offset, limit, links, null, includePermissions, includeStates);
    }

    /**
     * Preserves every existing 11-arg call site (this was the canonical constructor before
     * includePermissions/includeStates were added) -- both default to null.
     */
    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit, @Nullable Map<String, LinkProjectionSpec> links) {
        this(itemTypeName, traitName, sortField, sortDirection, filter, facets, facetFilters, stateMachineFacets, offset, limit, links, null, null);
    }

    /**
     * Preserves every existing 10-arg call site (this was the canonical/only constructor before links was added) --
     * links defaults to null.
     */
    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit) {
        this(itemTypeName, traitName, sortField, sortDirection, filter, facets, facetFilters, stateMachineFacets, offset, limit, null);
    }

    public CollectionProjectionSpec(String itemTypeName, String sortField, String sortDirection, Predicate filter) {
        this(itemTypeName, null, sortField, sortDirection, filter, null, null, null, null, null);
    }

    public CollectionProjectionSpec(String itemTypeName, String sortField, String sortDirection) {
        this(itemTypeName, null, sortField, sortDirection, null, null, null, null, null, null);
    }
}
