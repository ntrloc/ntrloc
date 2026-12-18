package org.ntrloc.graph.db.partition.schema.definition.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/** Replaces what the item end of an item–binary link type says: its name, limits, and the binary type or trait it accepts
 * (absent: any binary). */
public record UpdateBinaryLinkPerspectiveDefinitionMutation(UUID id, String name, String description, Integer minCardinality,
                                                            @Nullable Integer maxCardinality, @Nullable String accepts)
        implements DefinitionMutation {
}
