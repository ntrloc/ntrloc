package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

public record ExistingControlledListReference(UUID listId) implements ControlledListReference {
}
