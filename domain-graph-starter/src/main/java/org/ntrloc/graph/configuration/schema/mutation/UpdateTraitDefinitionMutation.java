package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

public record UpdateTraitDefinitionMutation(UUID id, String name, @Nullable String description) implements DefinitionMutation {
}
