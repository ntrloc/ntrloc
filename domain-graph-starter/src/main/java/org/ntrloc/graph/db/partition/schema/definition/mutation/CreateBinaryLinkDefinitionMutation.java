package org.ntrloc.graph.db.partition.schema.definition.mutation;

import java.util.List;

/** A new item–binary link type: its item end (the only perspective) and the link's own properties and groups. */
public record CreateBinaryLinkDefinitionMutation(CreateBinaryLinkPerspectiveDefinitionMutation perspective,
                                                 List<CreatePropertyDefinitionMutation> properties,
                                                 List<CreatePropertyGroupDefinitionMutation> groups) implements DefinitionMutation {
    public CreateBinaryLinkDefinitionMutation {
        if (properties == null) properties = List.of();
        if (groups == null) groups = List.of();
    }
}
