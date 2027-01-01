/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A single-item projection: one item, by its type and id, with the links, properties and binaries asked for.
 *
 * @param itemTypeName         the item's type, or one of its supertypes, by name
 * @param itemId               the item
 * @param links                the links to follow: null for every direct link, one hop; otherwise only those named
 * @param properties           as ProjectionSpec#properties
 * @param includePermissions   as ProjectionSpec#includePermissions
 * @param includeStates        as ProjectionSpec#includeStates
 * @param includeDisplayBinary as ProjectionSpec#includeDisplayBinary
 * @param binaries             the binaries the item holds, by binary link name: null for every binary link, one hop
 *                             (ItemBinaryLinkProjectionSpec.ALL); otherwise only these
 * @param aggregates           what to work out about the item, by the name the client gives each; null for none
 */
public record ItemProjectionSpec(String itemTypeName, UUID itemId,
                                  @Nullable Map<String, LinkProjectionSpec> links,
                                  @Nullable List<String> properties,
                                  @Nullable Boolean includePermissions,
                                  @Nullable Boolean includeStates,
                                  @Nullable Boolean includeDisplayBinary,
                                  @Nullable Map<String, ItemBinaryLinkProjectionSpec> binaries,
                                  @Nullable Map<String, AggregateSpec> aggregates) implements ProjectionSpec {

    /**
     * A spec with no aggregates asked for.
     *
     * @param itemTypeName the item's type, or a supertype, by name
     * @param itemId the item
     * @param links the links to follow
     * @param properties the properties to return; null for all
     * @param includePermissions whether to work out permissions
     * @param includeStates whether to work out states
     * @param includeDisplayBinary whether to include the display binary
     * @param binaries the binaries to include
     */
    public ItemProjectionSpec(String itemTypeName, UUID itemId, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable List<String> properties, @Nullable Boolean includePermissions, @Nullable Boolean includeStates,
            @Nullable Boolean includeDisplayBinary, @Nullable Map<String, ItemBinaryLinkProjectionSpec> binaries) {
        this(itemTypeName, itemId, links, properties, includePermissions, includeStates, includeDisplayBinary, binaries, null);
    }

    /**
     * A spec with no binaries asked for.
     *
     * @param itemTypeName the item's type, or a supertype, by name
     * @param itemId the item
     * @param links the links to follow
     * @param properties the properties to return; null for all
     * @param includePermissions whether to work out permissions
     * @param includeStates whether to work out states
     * @param includeDisplayBinary whether to include the display binary
     */
    public ItemProjectionSpec(String itemTypeName, UUID itemId, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable List<String> properties, @Nullable Boolean includePermissions, @Nullable Boolean includeStates,
            @Nullable Boolean includeDisplayBinary) {
        this(itemTypeName, itemId, links, properties, includePermissions, includeStates, includeDisplayBinary, null);
    }
    /**
     * A spec with no display binary or binaries asked for.
     *
     * @param itemTypeName the item's type, or a supertype, by name
     * @param itemId the item
     * @param links the links to follow
     * @param properties the properties to return; null for all
     * @param includePermissions whether to work out permissions
     * @param includeStates whether to work out states
     */
    public ItemProjectionSpec(String itemTypeName, UUID itemId, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable List<String> properties, @Nullable Boolean includePermissions, @Nullable Boolean includeStates) {
        this(itemTypeName, itemId, links, properties, includePermissions, includeStates, null);
    }

    /**
     * A spec returning every property, with no display binary or binaries.
     *
     * @param itemTypeName the item's type, or a supertype, by name
     * @param itemId the item
     * @param links the links to follow
     * @param includePermissions whether to work out permissions
     * @param includeStates whether to work out states
     */
    public ItemProjectionSpec(String itemTypeName, UUID itemId, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable Boolean includePermissions, @Nullable Boolean includeStates) {
        this(itemTypeName, itemId, links, null, includePermissions, includeStates, null);
    }

    /**
     * A spec following these links, and nothing else.
     *
     * @param itemTypeName the item's type, or a supertype, by name
     * @param itemId the item
     * @param links the links to follow
     */
    public ItemProjectionSpec(String itemTypeName, UUID itemId, @Nullable Map<String, LinkProjectionSpec> links) {
        this(itemTypeName, itemId, links, null, null, null, null);
    }

    /**
     * A spec for the item alone.
     *
     * @param itemTypeName the item's type, or a supertype, by name
     * @param itemId the item
     */
    public ItemProjectionSpec(String itemTypeName, UUID itemId) {
        this(itemTypeName, itemId, null, null, null, null, null);
    }
}
