/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * Replaces an item type's own fields.
 *
 * @param id the item type
 * @param name its name
 * @param description its description
 * @param supertypeId its supertype
 * @param abstractType whether it is abstract
 * @param displayLabelPattern its display label pattern
 */
public record UpdateItemDefinitionMutation(UUID id, String name, String description,
                                            @Nullable UUID supertypeId, boolean abstractType,
                                            @Nullable String displayLabelPattern) implements DefinitionMutation {
}
