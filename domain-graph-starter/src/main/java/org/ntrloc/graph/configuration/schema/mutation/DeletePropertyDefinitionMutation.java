/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

/**
 * Removes a property.
 *
 * @param id the property
 */
public record DeletePropertyDefinitionMutation(UUID id) implements DefinitionMutation {
}
