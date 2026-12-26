/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.List;

/**
 * A new item link type: its perspectives, and its own properties and groups.
 *
 * @param properties the link's properties
 * @param perspectives its perspectives
 * @param groups the link's property groups
 */
public record CreateLinkDefinitionMutation(List<CreatePropertyDefinitionMutation> properties,
                                            List<CreatePerspectiveDefinitionMutation> perspectives,
                                            List<CreatePropertyGroupDefinitionMutation> groups) implements DefinitionMutation {

    /** Treats unset lists as empty. */
    public CreateLinkDefinitionMutation {
        if (properties == null) properties = List.of();
        if (groups == null) groups = List.of();
    }

    /**
     * A link type with no property groups.
     *
     * @param properties the link's properties
     * @param perspectives its perspectives
     */
    public CreateLinkDefinitionMutation(List<CreatePropertyDefinitionMutation> properties, List<CreatePerspectiveDefinitionMutation> perspectives) {
        this(properties, perspectives, List.of());
    }
}
