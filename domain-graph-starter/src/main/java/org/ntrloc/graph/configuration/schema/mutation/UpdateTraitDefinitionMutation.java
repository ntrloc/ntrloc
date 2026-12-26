/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * Renames a trait, or changes its description.
 *
 * @param id the trait
 * @param name its name
 * @param description its description
 */
public record UpdateTraitDefinitionMutation(UUID id, String name, @Nullable String description) implements DefinitionMutation {
}
