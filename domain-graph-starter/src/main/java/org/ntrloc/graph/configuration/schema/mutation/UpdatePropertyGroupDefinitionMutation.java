/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

/**
 * Renames a property group, or changes its description.
 *
 * @param id the group
 * @param name its name
 * @param description its description
 */
public record UpdatePropertyGroupDefinitionMutation(UUID id, String name, String description) implements DefinitionMutation {
}
