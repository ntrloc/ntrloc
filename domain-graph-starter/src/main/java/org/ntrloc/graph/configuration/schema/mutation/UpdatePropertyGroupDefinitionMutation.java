package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

public record UpdatePropertyGroupDefinitionMutation(UUID id, String name, String description) implements DefinitionMutation {
}
