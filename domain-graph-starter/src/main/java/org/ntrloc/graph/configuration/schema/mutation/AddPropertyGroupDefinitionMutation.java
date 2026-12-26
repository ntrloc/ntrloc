/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.ntrloc.graph.configuration.schema.PropertyContainerKind;

import java.util.List;
import java.util.UUID;

/**
 * Adds a property group under an existing parent (an item type, trait, link type or group), with its initial contents
 * (CreatePropertyGroupDefinitionMutation).
 *
 * @param parentKind what kind of parent
 * @param parentId the parent
 * @param name its name
 * @param description its description
 * @param properties its properties
 * @param groups its groups
 */
public record AddPropertyGroupDefinitionMutation(PropertyContainerKind parentKind, UUID parentId, String name, String description,
                                                  List<CreatePropertyDefinitionMutation> properties,
                                                  List<CreatePropertyGroupDefinitionMutation> groups) implements DefinitionMutation {
    /** Treats unset lists as empty. */
    public AddPropertyGroupDefinitionMutation {
        if (properties == null) properties = List.of();
        if (groups == null) groups = List.of();
    }
}
