/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * Changes nothing: fails the batch with a SchemaConflictException unless the item type's own fields still hold these
 * values. An editor puts it first in a save, with the values it started from, so someone else's change made in the
 * meantime is reported instead of overwritten.
 *
 * @param id the item type
 * @param name its name as the editor saw it
 * @param description its description as the editor saw it
 * @param supertypeId its supertype as the editor saw it
 * @param abstractType whether it was abstract
 * @param displayLabelPattern its display label pattern as the editor saw it
 */
public record ExpectItemDefinitionMutation(UUID id, String name, @Nullable String description,
                                           @Nullable UUID supertypeId, boolean abstractType,
                                           @Nullable String displayLabelPattern) implements DefinitionMutation {
}
