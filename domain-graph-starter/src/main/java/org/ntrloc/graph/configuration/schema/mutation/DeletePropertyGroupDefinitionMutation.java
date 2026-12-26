/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

/**
 * Rejected unless the group is empty -- a group that still contains anything is never deleted, and never cascades into
 * what it holds.
 *
 * @param id the group
 */
public record DeletePropertyGroupDefinitionMutation(UUID id) implements DefinitionMutation {
}
