/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * A new item type, with its properties, groups and traits.
 *
 * @param name its name
 * @param description its description
 * @param properties its properties
 * @param supertypeId its supertype
 * @param abstractType whether it is abstract
 * @param displayLabelPattern its display label pattern
 * @param traitIds the traits it implements
 * @param groups its property groups
 * @param refId a tag later mutations in the batch can name it by; optional
 */
public record CreateItemDefinitionMutation(String name, String description, List<CreatePropertyDefinitionMutation> properties,
                                            @Nullable UUID supertypeId, boolean abstractType,
                                            @Nullable String displayLabelPattern, List<UUID> traitIds,
                                            List<CreatePropertyGroupDefinitionMutation> groups,
                                            @Nullable String refId) implements DefinitionMutation {

    /** Treats unset lists as empty: JSON that leaves traitIds or groups out deserializes through this constructor. */
    public CreateItemDefinitionMutation {
        if (properties == null) properties = List.of();
        if (traitIds == null) traitIds = List.of();
        if (groups == null) groups = List.of();
    }

    /**
     * An item type with no refId.
     *
     * @param name its name
     * @param description its description
     * @param properties its properties
     * @param supertypeId its supertype
     * @param abstractType whether it is abstract
     * @param displayLabelPattern its display label pattern
     * @param traitIds the traits it implements
     * @param groups its property groups
     */
    public CreateItemDefinitionMutation(String name, String description, List<CreatePropertyDefinitionMutation> properties,
                                         @Nullable UUID supertypeId, boolean abstractType,
                                         @Nullable String displayLabelPattern, List<UUID> traitIds,
                                         List<CreatePropertyGroupDefinitionMutation> groups) {
        this(name, description, properties, supertypeId, abstractType, displayLabelPattern, traitIds, groups, null);
    }

    /**
     * An item type with no refId or groups.
     *
     * @param name its name
     * @param description its description
     * @param properties its properties
     * @param supertypeId its supertype
     * @param abstractType whether it is abstract
     * @param displayLabelPattern its display label pattern
     * @param traitIds the traits it implements
     */
    public CreateItemDefinitionMutation(String name, String description, List<CreatePropertyDefinitionMutation> properties,
                                         @Nullable UUID supertypeId, boolean abstractType,
                                         @Nullable String displayLabelPattern, List<UUID> traitIds) {
        this(name, description, properties, supertypeId, abstractType, displayLabelPattern, traitIds, List.of());
    }

    /**
     * An item type with no refId, groups or traits.
     *
     * @param name its name
     * @param description its description
     * @param properties its properties
     * @param supertypeId its supertype
     * @param abstractType whether it is abstract
     * @param displayLabelPattern its display label pattern
     */
    public CreateItemDefinitionMutation(String name, String description, List<CreatePropertyDefinitionMutation> properties,
                                         @Nullable UUID supertypeId, boolean abstractType,
                                         @Nullable String displayLabelPattern) {
        this(name, description, properties, supertypeId, abstractType, displayLabelPattern, List.of(), List.of());
    }
}
