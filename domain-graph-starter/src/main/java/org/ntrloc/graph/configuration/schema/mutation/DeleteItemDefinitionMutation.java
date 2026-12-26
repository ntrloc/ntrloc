/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

/**
 * Removes an item type.
 *
 * @param id the item type
 */
public record DeleteItemDefinitionMutation(UUID id) implements DefinitionMutation {
}
