/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.ntrloc.graph.configuration.schema.PropertyContainerKind;

import java.util.UUID;

// Moves an existing property to a new parent -- an item type, a trait, a link type, or a property
// group. The property's current parent is looked up server-side (SchemaStore.
// findPropertyParent), not supplied by the caller, so a stale client can't move the wrong thing.
// Storage is untouched: register/ledger values are keyed by property id, never by containment
// path, so this only changes which parent column is set.
public record MovePropertyDefinitionMutation(UUID propertyId, PropertyContainerKind targetKind, UUID targetId) implements DefinitionMutation {
}
