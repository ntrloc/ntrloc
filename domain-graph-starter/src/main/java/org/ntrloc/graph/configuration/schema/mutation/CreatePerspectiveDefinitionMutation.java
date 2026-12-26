/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * One direction of a new link, on the item type or trait it belongs to: an existing one (itemId), or one created
 * earlier in the same batch (itemRefId, its CreateItemDefinitionMutation's refId). Exactly one of the two is given.
 * minimumOnCreate, maximumGoingForward: the limits apply going forward; absent means not.
 *
 * @param itemId the item type or trait it is on, if it exists already
 * @param name what this side calls the link
 * @param description its description
 * @param minCardinality how many links an item must have through it
 * @param maxCardinality how many it may have; null for any number
 * @param itemRefId instead of itemId: the refId of one created earlier in the batch
 * @param minimumOnCreate whether the minimum applies only to new items; absent means not
 * @param maximumGoingForward whether the maximum only stops links being added; absent means not
 */
public record CreatePerspectiveDefinitionMutation(@Nullable UUID itemId, String name, String description, Integer minCardinality,
                                                  Integer maxCardinality, @Nullable String itemRefId,
                                                  @Nullable Boolean minimumOnCreate, @Nullable Boolean maximumGoingForward) {

    /**
     * A perspective on an existing item type or trait, with limits that apply to every item.
     *
     * @param itemId the item type or trait
     * @param name what this side calls the link
     * @param description its description
     * @param minCardinality how many links an item must have through it
     * @param maxCardinality how many it may have; null for any number
     */
    public CreatePerspectiveDefinitionMutation(UUID itemId, String name, String description, Integer minCardinality, Integer maxCardinality) {
        this(itemId, name, description, minCardinality, maxCardinality, null, null, null);
    }

    /**
     * A perspective with limits that apply to every item.
     *
     * @param itemId the item type or trait it is on, if it exists already
     * @param name what this side calls the link
     * @param description its description
     * @param minCardinality how many links an item must have through it
     * @param maxCardinality how many it may have; null for any number
     * @param itemRefId instead of itemId: the refId of one created earlier in the batch
     */
    public CreatePerspectiveDefinitionMutation(@Nullable UUID itemId, String name, String description, Integer minCardinality,
                                               Integer maxCardinality, @Nullable String itemRefId) {
        this(itemId, name, description, minCardinality, maxCardinality, itemRefId, null, null);
    }
}
