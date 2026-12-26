/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

import org.springframework.lang.Nullable;

/**
 * Sets (or with perspectiveId null, clears) an item type's display binary: the binary link, its own or inherited, whose
 * binary represents its items visually, as the display label pattern does in words. It must hold at most one binary
 * (DisplayBinaryCheck). Not part of UpdateItemDefinitionMutation, which replaces everything it names: an editor that
 * doesn't know of this setting would otherwise clear it.
 *
 * @param itemTypeId the item type
 * @param perspectiveId the binary link perspective; null to clear it
 */
public record SetDisplayBinaryMutation(UUID itemTypeId, @Nullable UUID perspectiveId) implements DefinitionMutation {
}
