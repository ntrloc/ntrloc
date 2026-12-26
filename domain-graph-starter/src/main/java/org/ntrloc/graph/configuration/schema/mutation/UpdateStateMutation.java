/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * Changes a NORMAL state.
 *
 * @param id the state
 * @param name its name
 * @param description its description
 * @param entryProcessId the process run on entering it
 * @param exitProcessId the process run on leaving it
 */
public record UpdateStateMutation(UUID id, String name, @Nullable String description,
                                  @Nullable String entryProcessId, @Nullable String exitProcessId) implements DefinitionMutation {
}
