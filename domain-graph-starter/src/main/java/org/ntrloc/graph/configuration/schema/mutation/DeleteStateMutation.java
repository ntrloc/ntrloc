/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

/**
 * Removes a state, with its transitions.
 *
 * @param id the state
 */
public record DeleteStateMutation(UUID id) implements DefinitionMutation {
}
