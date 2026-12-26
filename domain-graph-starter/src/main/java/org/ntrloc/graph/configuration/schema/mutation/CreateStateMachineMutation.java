/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * A new state machine on an item type, born with its START and END pseudostates.
 *
 * @param itemDefinitionId the item type
 * @param name its name
 * @param description its description
 */
public record CreateStateMachineMutation(UUID itemDefinitionId, String name, @Nullable String description) implements DefinitionMutation {
}
