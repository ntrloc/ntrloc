package org.ntrloc.graph.db.partition.schema.definition.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/** The limits apply going forward when minimumOnCreate or maximumGoingForward says so (docs/ntrloc-schema-evolution-plan.md decision 20); absent means not. */
public record UpdatePerspectiveDefinitionMutation(UUID id, String name, String description, Integer minCardinality, Integer maxCardinality,
                                                  @Nullable Boolean minimumOnCreate, @Nullable Boolean maximumGoingForward)
        implements DefinitionMutation {

    public UpdatePerspectiveDefinitionMutation(UUID id, String name, String description, Integer minCardinality, Integer maxCardinality) {
        this(id, name, description, minCardinality, maxCardinality, null, null);
    }
}
