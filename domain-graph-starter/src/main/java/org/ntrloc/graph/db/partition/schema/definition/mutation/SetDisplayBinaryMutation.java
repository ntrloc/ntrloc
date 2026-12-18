package org.ntrloc.graph.db.partition.schema.definition.mutation;

import java.util.UUID;

import org.springframework.lang.Nullable;

/**
 * Sets (or with perspectiveId null, clears) an item type's display binary: the binary link, its own or inherited, whose
 * binary represents its items visually, as the display label pattern does in words. It must hold at most one binary
 * (DisplayBinaryCheck). Not part of UpdateItemDefinitionMutation, which replaces everything it names: an editor that
 * doesn't know of this setting would otherwise clear it.
 */
public record SetDisplayBinaryMutation(UUID itemTypeId, @Nullable UUID perspectiveId) implements DefinitionMutation {
}
