package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

public record RemoveTraitMutation(UUID itemId, UUID traitId) implements DefinitionMutation {}
