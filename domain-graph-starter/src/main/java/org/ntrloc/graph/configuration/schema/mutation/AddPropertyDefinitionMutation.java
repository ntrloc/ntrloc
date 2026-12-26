/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.springframework.lang.Nullable;

import java.util.UUID;

/** Adds a property to an item type, trait, link type or group. controlledListId attaches that list in the same step. */
public record AddPropertyDefinitionMutation(PropertyContainerKind parentKind, UUID parentId, String name, String description,
                                            PropertyType propertyType, PropertyCardinality cardinality, PropertyUsage usage,
                                            boolean facetable, @Nullable UUID controlledListId) implements DefinitionMutation {

    public AddPropertyDefinitionMutation(PropertyContainerKind parentKind, UUID parentId, String name, String description,
                                         PropertyType propertyType, PropertyCardinality cardinality, PropertyUsage usage,
                                         boolean facetable) {
        this(parentKind, parentId, name, description, propertyType, cardinality, usage, facetable, null);
    }
}
