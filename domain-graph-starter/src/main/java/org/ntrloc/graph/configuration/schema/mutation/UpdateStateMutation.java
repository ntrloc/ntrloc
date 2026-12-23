/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

public record UpdateStateMutation(UUID id, String name, @Nullable String description,
                                  @Nullable String entryProcessId, @Nullable String exitProcessId) implements DefinitionMutation {
}
