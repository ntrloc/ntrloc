/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

/**
 * Removes an item–binary link type.
 *
 * @param id the link type
 */
public record DeleteBinaryLinkDefinitionMutation(UUID id) implements DefinitionMutation {
}
