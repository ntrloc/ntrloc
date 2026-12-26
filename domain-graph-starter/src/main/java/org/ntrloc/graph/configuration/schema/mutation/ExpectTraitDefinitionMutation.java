/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * Changes nothing: fails the batch with a SchemaConflictException unless the trait's own fields still hold these values
 * -- the trait counterpart to ExpectItemDefinitionMutation.
 *
 * @param id the trait
 * @param name its name as the editor saw it
 * @param description its description as the editor saw it
 */
public record ExpectTraitDefinitionMutation(UUID id, String name, @Nullable String description) implements DefinitionMutation {
}
