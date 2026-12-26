/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

/**
 * Removes a transition.
 *
 * @param id the transition
 */
public record DeleteTransitionMutation(UUID id) implements DefinitionMutation {
}
