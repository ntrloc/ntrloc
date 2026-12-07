package org.ntrloc.graph.db.partition.schema.definition.mutation;

import java.util.Map;
import java.util.UUID;

/**
 * Brings back a removed item type, trait, link type, property group or property, with everything its removal took
 * along (docs/ntrloc-schema-evolution-plan.md decisions 31, 43, 45, 46). `names`: a new name for any element coming
 * back whose own is taken now, by its id; may be null.
 */
public record RestoreDefinitionMutation(UUID id, Map<UUID, String> names) implements DefinitionMutation {
    public RestoreDefinitionMutation {
        names = names == null ? Map.of() : Map.copyOf(names);
    }
}
