/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

// One direction of a new link, on the item type or trait it belongs to: an existing one (itemId),
// or one created earlier in the same batch (itemRefId, its CreateItemDefinitionMutation's refId).
// Exactly one of the two is given. minimumOnCreate, maximumGoingForward: the limits apply going forward
// (docs/ntrloc-schema-evolution-plan.md decision 20); absent means not.
public record CreatePerspectiveDefinitionMutation(@Nullable UUID itemId, String name, String description, Integer minCardinality,
                                                  Integer maxCardinality, @Nullable String itemRefId,
                                                  @Nullable Boolean minimumOnCreate, @Nullable Boolean maximumGoingForward) {

    public CreatePerspectiveDefinitionMutation(UUID itemId, String name, String description, Integer minCardinality, Integer maxCardinality) {
        this(itemId, name, description, minCardinality, maxCardinality, null, null, null);
    }

    public CreatePerspectiveDefinitionMutation(@Nullable UUID itemId, String name, String description, Integer minCardinality,
                                               Integer maxCardinality, @Nullable String itemRefId) {
        this(itemId, name, description, minCardinality, maxCardinality, itemRefId, null, null);
    }
}
