/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.List;

/**
 * A new trait, with its properties and groups.
 *
 * @param name its name
 * @param description its description
 * @param properties its properties
 * @param groups its property groups
 * @param refId a tag later mutations in the batch can name it by; optional
 */
public record CreateTraitDefinitionMutation(String name, String description, List<CreatePropertyDefinitionMutation> properties,
                                             List<CreatePropertyGroupDefinitionMutation> groups,
                                             @Nullable String refId) implements DefinitionMutation {

    /** Treats unset lists as empty. */
    public CreateTraitDefinitionMutation {
        if (properties == null) properties = List.of();
        if (groups == null) groups = List.of();
    }

    /**
     * A trait with no refId.
     *
     * @param name its name
     * @param description its description
     * @param properties its properties
     * @param groups its property groups
     */
    public CreateTraitDefinitionMutation(String name, String description, List<CreatePropertyDefinitionMutation> properties,
                                          List<CreatePropertyGroupDefinitionMutation> groups) {
        this(name, description, properties, groups, null);
    }

    /**
     * A trait with no refId or groups.
     *
     * @param name its name
     * @param description its description
     * @param properties its properties
     */
    public CreateTraitDefinitionMutation(String name, String description, List<CreatePropertyDefinitionMutation> properties) {
        this(name, description, properties, List.of());
    }
}
