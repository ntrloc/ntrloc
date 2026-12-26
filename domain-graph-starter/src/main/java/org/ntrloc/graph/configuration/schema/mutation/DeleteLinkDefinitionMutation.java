/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

/**
 * Removes an item link type.
 *
 * @param id the link type
 */
public record DeleteLinkDefinitionMutation(UUID id) implements DefinitionMutation {
}
