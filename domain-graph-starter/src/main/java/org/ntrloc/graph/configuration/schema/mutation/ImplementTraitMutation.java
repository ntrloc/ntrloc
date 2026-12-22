package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

public record ImplementTraitMutation(UUID itemId, UUID traitId) implements DefinitionMutation {}
