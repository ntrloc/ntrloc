/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.List;

/**
 * A new item–binary link type: its item end (the only perspective) and the link's own properties and groups.
 *
 * @param perspective its item end
 * @param properties the link's properties
 * @param groups the link's property groups
 */
public record CreateBinaryLinkDefinitionMutation(CreateBinaryLinkPerspectiveDefinitionMutation perspective,
                                                 List<CreatePropertyDefinitionMutation> properties,
                                                 List<CreatePropertyGroupDefinitionMutation> groups) implements DefinitionMutation {
    /** Treats unset lists as empty. */
    public CreateBinaryLinkDefinitionMutation {
        if (properties == null) properties = List.of();
        if (groups == null) groups = List.of();
    }
}
