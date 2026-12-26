/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

/**
 * Removes a state machine.
 *
 * @param id the state machine
 */
public record DeleteStateMachineMutation(UUID id) implements DefinitionMutation {
}
