/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * The limits apply going forward when minimumOnCreate or maximumGoingForward says so; absent means not.
 *
 * @param id the perspective
 * @param name what this side calls the link
 * @param description its description
 * @param minCardinality how many links an item must have through it
 * @param maxCardinality how many it may have; null for any number
 * @param minimumOnCreate whether the minimum applies only to new items; absent means not
 * @param maximumGoingForward whether the maximum only stops links being added; absent means not
 */
public record UpdatePerspectiveDefinitionMutation(UUID id, String name, String description, Integer minCardinality, Integer maxCardinality,
                                                  @Nullable Boolean minimumOnCreate, @Nullable Boolean maximumGoingForward)
        implements DefinitionMutation {

    /**
     * An update whose limits apply to every item.
     *
     * @param id the perspective
     * @param name what this side calls the link
     * @param description its description
     * @param minCardinality how many links an item must have through it
     * @param maxCardinality how many it may have; null for any number
     */
    public UpdatePerspectiveDefinitionMutation(UUID id, String name, String description, Integer minCardinality, Integer maxCardinality) {
        this(id, name, description, minCardinality, maxCardinality, null, null);
    }
}
