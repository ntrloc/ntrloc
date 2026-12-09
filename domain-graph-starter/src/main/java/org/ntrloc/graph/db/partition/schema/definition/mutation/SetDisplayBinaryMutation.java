package org.ntrloc.graph.db.partition.schema.definition.mutation;

import java.util.UUID;

import org.springframework.lang.Nullable;

/**
 * Sets (or with propertyId null, clears) an item type's display binary: the binary property whose value represents its
 * items visually, as the display label pattern does in words. It must be a top-level binary property the type has, its
 * own or inherited (DisplayBinaryCheck). Not part of UpdateItemDefinitionMutation, which replaces everything it names:
 * an editor that doesn't know of this setting would otherwise clear it.
 */
public record SetDisplayBinaryMutation(UUID itemTypeId, @Nullable UUID propertyId) implements DefinitionMutation {
}
