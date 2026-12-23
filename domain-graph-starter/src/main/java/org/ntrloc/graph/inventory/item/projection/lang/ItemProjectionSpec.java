/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ItemProjectionSpec(String itemTypeName, UUID itemId,
                                  @Nullable Map<String, LinkProjectionSpec> links,
                                  // See ProjectionSpec's own comment -- null returns every
                                  // property (unchanged); non-null, even empty, returns only
                                  // these.
                                  @Nullable List<String> properties,
                                  @Nullable Boolean includePermissions,
                                  @Nullable Boolean includeStates,
                                  @Nullable Boolean includeDisplayBinary,
                                  // The binaries the item holds, by binary link name (docs/ntrloc-binary-space-plan.md §5.3).
                                  // Null: every binary link, one hop (ItemBinaryLinkProjectionSpec.ALL); non-null, only these.
                                  @Nullable Map<String, ItemBinaryLinkProjectionSpec> binaries) implements ProjectionSpec {

    public ItemProjectionSpec(String itemTypeName, UUID itemId, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable List<String> properties, @Nullable Boolean includePermissions, @Nullable Boolean includeStates,
            @Nullable Boolean includeDisplayBinary) {
        this(itemTypeName, itemId, links, properties, includePermissions, includeStates, includeDisplayBinary, null);
    }
    // The canonical shape before includeDisplayBinary was added: none is returned.
    public ItemProjectionSpec(String itemTypeName, UUID itemId, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable List<String> properties, @Nullable Boolean includePermissions, @Nullable Boolean includeStates) {
        this(itemTypeName, itemId, links, properties, includePermissions, includeStates, null);
    }

    // Preserves the pre-existing 5-arg call shape (this was the canonical constructor before
    // properties was added) -- defaults to null (every property, unchanged).
    public ItemProjectionSpec(String itemTypeName, UUID itemId, @Nullable Map<String, LinkProjectionSpec> links,
            @Nullable Boolean includePermissions, @Nullable Boolean includeStates) {
        this(itemTypeName, itemId, links, null, includePermissions, includeStates, null);
    }

    public ItemProjectionSpec(String itemTypeName, UUID itemId, @Nullable Map<String, LinkProjectionSpec> links) {
        this(itemTypeName, itemId, links, null, null, null, null);
    }

    public ItemProjectionSpec(String itemTypeName, UUID itemId) {
        this(itemTypeName, itemId, null, null, null, null, null);
    }
}
