package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

public record DeleteStateMutation(UUID id) implements DefinitionMutation {
}
