/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Where a read takes items' categories from: live's register, or a sandbox. A sandbox holds the categories of the item
 * types its changeset's pipelines change (heldItemTypeIds), and the rest read live's, so a read that touches no held
 * type is live's own SQL. categoryNames: the sandbox's categories, as its changeset has them.
 */
public sealed interface CategorySource {

    /** Live's categories. */
    enum Live implements CategorySource {
        /** The one instance. */
        INSTANCE
    }

    /**
     * A sandbox's categories, for the item types its changeset's pipelines change.
     *
     * @param sandboxId the sandbox
     * @param heldItemTypeIds the item types whose categories are the sandbox's
     * @param categoryNames the sandbox's categories, by id
     */
    record Sandbox(UUID sandboxId, Set<UUID> heldItemTypeIds, Map<UUID, String> categoryNames) implements CategorySource {
        /** Copies the sets. */
        public Sandbox {
            heldItemTypeIds = Set.copyOf(heldItemTypeIds);
            categoryNames = Map.copyOf(categoryNames);
        }
    }

    /**
     * Whether the type's categories are the sandbox's own.
     *
     * @param itemTypeId the item type
     * @return whether they are
     */
    default boolean holds(UUID itemTypeId) {
        return this instanceof Sandbox s && s.heldItemTypeIds().contains(itemTypeId);
    }

    /**
     * Whether any type's categories are the sandbox's own.
     *
     * @return whether any are
     */
    default boolean holdsAny() {
        return this instanceof Sandbox s && !s.heldItemTypeIds().isEmpty();
    }
}
