/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * Replaces what the item end of an item–binary link type says: its name, limits, and the binary type or trait it accepts
 * (absent: any binary).
 *
 * @param id the perspective
 * @param name its name
 * @param description its description
 * @param minCardinality how many binaries an item must hold through it
 * @param maxCardinality how many it may hold; null for any number
 * @param accepts the binary type or trait it takes, by name; absent for any
 */
public record UpdateBinaryLinkPerspectiveDefinitionMutation(UUID id, String name, String description, Integer minCardinality,
                                                            @Nullable Integer maxCardinality, @Nullable String accepts)
        implements DefinitionMutation {
}
