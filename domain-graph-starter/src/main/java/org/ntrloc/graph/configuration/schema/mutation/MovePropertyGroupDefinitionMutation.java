/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.ntrloc.graph.configuration.schema.PropertyContainerKind;

import java.util.UUID;

/**
 * Moves an existing property group, with everything in it, to a new parent. The current parent is looked up
 * server-side, not supplied by the caller, so a stale client can't move the wrong thing. Storage is untouched:
 * register/ledger values are keyed by property id, never by containment path.
 *
 * @param groupId the group
 * @param targetKind what kind of parent it moves to
 * @param targetId the new parent
 */
public record MovePropertyGroupDefinitionMutation(UUID groupId, PropertyContainerKind targetKind, UUID targetId) implements DefinitionMutation {
}
