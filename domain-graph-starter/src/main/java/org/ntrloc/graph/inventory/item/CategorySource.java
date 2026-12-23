/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Where a read takes items' categories from: live's register, or a sandbox (docs/ntrloc-changesets-plan.md step 5.7).
 * A sandbox holds the categories of the item types its changeset's pipelines change (heldItemTypeIds), and the rest
 * read live's, so a read that touches no held type is live's own SQL. categoryNames: the sandbox's categories, as its
 * changeset has them.
 */
public sealed interface CategorySource {

    enum Live implements CategorySource { INSTANCE }

    record Sandbox(UUID sandboxId, Set<UUID> heldItemTypeIds, Map<UUID, String> categoryNames) implements CategorySource {
        public Sandbox {
            heldItemTypeIds = Set.copyOf(heldItemTypeIds);
            categoryNames = Map.copyOf(categoryNames);
        }
    }

    /** Whether the type's categories are the sandbox's own. */
    default boolean holds(UUID itemTypeId) {
        return this instanceof Sandbox s && s.heldItemTypeIds().contains(itemTypeId);
    }

    /** Whether any type's categories are the sandbox's own. */
    default boolean holdsAny() {
        return this instanceof Sandbox s && !s.heldItemTypeIds().isEmpty();
    }
}
