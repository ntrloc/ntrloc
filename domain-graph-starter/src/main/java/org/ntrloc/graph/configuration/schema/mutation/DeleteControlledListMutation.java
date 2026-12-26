/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

/**
 * Drops the list. Any property using it is auto-detached (schema_property.controlled_list_id FK is ON DELETE SET NULL)
 * -- list values are advisory, so no item data is affected.
 *
 * @param listId the controlled list
 */
public record DeleteControlledListMutation(UUID listId) implements DefinitionMutation {
}
