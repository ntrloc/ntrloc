/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.ntrloc.graph.inventory.lang.Predicate;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * A collection projection: a page of items of one type (or of every type with a trait), filtered, sorted and faceted,
 * with the links, properties and binaries asked for.
 *
 * @param itemTypeName         the item type, by name
 * @param traitName            instead of itemTypeName: every item type implementing this trait, through its supertypes
 *                             too
 * @param sort                 the order, a key at a time (SortSpec); null or empty for the default
 * @param filter               which items
 * @param facets               the properties to count values of
 * @param facetFilters         facet selections
 * @param stateMachineFacets   state machines to facet by current state; unlike facets, empty means none, as each costs
 *                             a query
 * @param offset               how many items to skip; missing or negative is 0
 * @param limit                how many to return; missing gets the default page size, and any limit is capped
 * @param links                the links to follow: null for every direct link, one hop; otherwise only those named
 *                             (LinkProjectionSpec)
 * @param properties           as ProjectionSpec#properties
 * @param includePermissions   as ProjectionSpec#includePermissions
 * @param includeStates        as ProjectionSpec#includeStates
 * @param categories           only items in at least one of these categories (by name), of those the caller can read;
 *                             a name no category has matches nothing; null for no such restriction
 * @param includeDisplayBinary as ProjectionSpec#includeDisplayBinary
 * @param binaries             the binaries each item holds, by binary link name: null for every binary link, one hop
 *                             (ItemBinaryLinkProjectionSpec.ALL); otherwise only these
 * @param aggregates           what to work out about each item, by the name the client gives each (only those allowed
 *                             in collections: AggregateSpec#inCollections); null for none
 */
public record CollectionProjectionSpec(
        String itemTypeName,
        @Nullable String traitName,
        @Nullable List<SortSpec> sort,
        @Nullable Predicate filter,
        @Nullable List<String> facets,
        @Nullable List<FacetFilter> facetFilters,
        @Nullable List<String> stateMachineFacets,
        @Nullable Integer offset,
        @Nullable Integer limit,
        @Nullable Map<String, LinkProjectionSpec> links,
        @Nullable List<String> properties,
        @Nullable Boolean includePermissions,
        @Nullable Boolean includeStates,
        @Nullable List<String> categories,
        @Nullable Boolean includeDisplayBinary,
        @Nullable Map<String, ItemBinaryLinkProjectionSpec> binaries,
        @Nullable Map<String, AggregateSpec> aggregates
) implements ProjectionSpec {

    /**
     * A spec ordered by one field (a property, or a SYSTEM field), with no aggregates.
     *
     * @param itemTypeName the item type, by name
     * @param traitName instead of itemTypeName: a trait
     * @param sortField the field to sort on; null for the default order
     * @param sortDirection ASC or DESC
     * @param filter which items
     * @param facets the properties to count values of
     * @param facetFilters facet selections
     * @param stateMachineFacets state machines to facet by current state
     * @param offset how many items to skip
     * @param limit how many to return
     * @param links the links to follow
     * @param properties the properties to return; null for all
     * @param includePermissions whether to work out permissions
     * @param includeStates whether to work out states
     * @param categories only items in these categories
     * @param includeDisplayBinary whether to include display binaries
     * @param binaries the binaries to include
     */
    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable List<String> properties, @Nullable Boolean includePermissions, @Nullable Boolean includeStates,
            @Nullable List<String> categories, @Nullable Boolean includeDisplayBinary, @Nullable Map<String, ItemBinaryLinkProjectionSpec> binaries) {
        this(itemTypeName, traitName, SortSpec.byField(sortField, sortDirection), filter, facets, facetFilters, stateMachineFacets, offset, limit,
                links, properties, includePermissions, includeStates, categories, includeDisplayBinary, binaries, null);
    }

    /**
     * A spec with no binaries asked for.
     *
     * @param itemTypeName the item type, by name
     * @param traitName instead of itemTypeName: a trait
     * @param sortField the property to sort on
     * @param sortDirection ASC or DESC
     * @param filter which items
     * @param facets the properties to count values of
     * @param facetFilters facet selections
     * @param stateMachineFacets state machines to facet by current state
     * @param offset how many items to skip
     * @param limit how many to return
     * @param links the links to follow
     * @param properties the properties to return; null for all
     * @param includePermissions whether to work out permissions
     * @param includeStates whether to work out states
     * @param categories only items in one of these categories, by name
     * @param includeDisplayBinary whether to include display binaries
     */
    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable List<String> properties, @Nullable Boolean includePermissions, @Nullable Boolean includeStates,
            @Nullable List<String> categories, @Nullable Boolean includeDisplayBinary) {
        this(itemTypeName, traitName, sortField, sortDirection, filter, facets, facetFilters, stateMachineFacets, offset, limit, links,
                properties, includePermissions, includeStates, categories, includeDisplayBinary, null);
    }
    /**
     * A spec with no display binaries or binaries asked for.
     *
     * @param itemTypeName the item type, by name
     * @param traitName instead of itemTypeName: a trait
     * @param sortField the property to sort on
     * @param sortDirection ASC or DESC
     * @param filter which items
     * @param facets the properties to count values of
     * @param facetFilters facet selections
     * @param stateMachineFacets state machines to facet by current state
     * @param offset how many items to skip
     * @param limit how many to return
     * @param links the links to follow
     * @param properties the properties to return; null for all
     * @param includePermissions whether to work out permissions
     * @param includeStates whether to work out states
     * @param categories only items in one of these categories, by name
     */
    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable List<String> properties, @Nullable Boolean includePermissions, @Nullable Boolean includeStates,
            @Nullable List<String> categories) {
        this(itemTypeName, traitName, sortField, sortDirection, filter, facets, facetFilters, stateMachineFacets, offset, limit, links,
                properties, includePermissions, includeStates, categories, null);
    }

    /**
     * A spec with no category restriction, display binaries or binaries.
     *
     * @param itemTypeName the item type, by name
     * @param traitName instead of itemTypeName: a trait
     * @param sortField the property to sort on
     * @param sortDirection ASC or DESC
     * @param filter which items
     * @param facets the properties to count values of
     * @param facetFilters facet selections
     * @param stateMachineFacets state machines to facet by current state
     * @param offset how many items to skip
     * @param limit how many to return
     * @param links the links to follow
     * @param properties the properties to return; null for all
     * @param includePermissions whether to work out permissions
     * @param includeStates whether to work out states
     */
    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable List<String> properties, @Nullable Boolean includePermissions, @Nullable Boolean includeStates) {
        this(itemTypeName, traitName, sortField, sortDirection, filter, facets, facetFilters, stateMachineFacets, offset, limit, links,
                properties, includePermissions, includeStates, null);
    }

    /**
     * A spec returning every property, with no category restriction, display binaries or binaries.
     *
     * @param itemTypeName the item type, by name
     * @param traitName instead of itemTypeName: a trait
     * @param sortField the property to sort on
     * @param sortDirection ASC or DESC
     * @param filter which items
     * @param facets the properties to count values of
     * @param facetFilters facet selections
     * @param stateMachineFacets state machines to facet by current state
     * @param offset how many items to skip
     * @param limit how many to return
     * @param links the links to follow
     * @param includePermissions whether to work out permissions
     * @param includeStates whether to work out states
     */
    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable Boolean includePermissions, @Nullable Boolean includeStates) {
        this(itemTypeName, traitName, sortField, sortDirection, filter, facets, facetFilters, stateMachineFacets, offset, limit, links, null, includePermissions, includeStates);
    }

    /**
     * A spec without permissions or states, returning every property.
     *
     * @param itemTypeName the item type, by name
     * @param traitName instead of itemTypeName: a trait
     * @param sortField the property to sort on
     * @param sortDirection ASC or DESC
     * @param filter which items
     * @param facets the properties to count values of
     * @param facetFilters facet selections
     * @param stateMachineFacets state machines to facet by current state
     * @param offset how many items to skip
     * @param limit how many to return
     * @param links the links to follow
     */
    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit, @Nullable Map<String, LinkProjectionSpec> links) {
        this(itemTypeName, traitName, sortField, sortDirection, filter, facets, facetFilters, stateMachineFacets, offset, limit, links, null, null);
    }

    /**
     * A spec following every direct link, without permissions or states, returning every property.
     *
     * @param itemTypeName the item type, by name
     * @param traitName instead of itemTypeName: a trait
     * @param sortField the property to sort on
     * @param sortDirection ASC or DESC
     * @param filter which items
     * @param facets the properties to count values of
     * @param facetFilters facet selections
     * @param stateMachineFacets state machines to facet by current state
     * @param offset how many items to skip
     * @param limit how many to return
     */
    public CollectionProjectionSpec(String itemTypeName, @Nullable String traitName, @Nullable String sortField,
            @Nullable String sortDirection, @Nullable Predicate filter, @Nullable List<String> facets,
            @Nullable List<FacetFilter> facetFilters, @Nullable List<String> stateMachineFacets,
            @Nullable Integer offset, @Nullable Integer limit) {
        this(itemTypeName, traitName, sortField, sortDirection, filter, facets, facetFilters, stateMachineFacets, offset, limit, null);
    }

    /**
     * A spec with a filter and sort, and nothing else.
     *
     * @param itemTypeName the item type, by name
     * @param sortField the property to sort on
     * @param sortDirection ASC or DESC
     * @param filter which items
     */
    public CollectionProjectionSpec(String itemTypeName, String sortField, String sortDirection, Predicate filter) {
        this(itemTypeName, null, sortField, sortDirection, filter, null, null, null, null, null);
    }

    /**
     * A spec with a sort, and nothing else.
     *
     * @param itemTypeName the item type, by name
     * @param sortField the property to sort on
     * @param sortDirection ASC or DESC
     */
    public CollectionProjectionSpec(String itemTypeName, String sortField, String sortDirection) {
        this(itemTypeName, null, sortField, sortDirection, null, null, null, null, null, null);
    }
}
