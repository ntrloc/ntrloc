/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.ntrloc.graph.configuration.schema.PropertyContainerKind;

import java.util.UUID;

/**
 * Moves a property to another parent; its current one is looked up, not given. Values are keyed by id, so storage is
 * untouched.
 *
 * @param propertyId the property
 * @param targetKind what kind of parent it moves to
 * @param targetId the new parent
 */
public record MovePropertyDefinitionMutation(UUID propertyId, PropertyContainerKind targetKind, UUID targetId) implements DefinitionMutation {
}
