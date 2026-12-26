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

/**
 * Adds a property to an item type, trait, link type or group. controlledListId attaches that list in the same step.
 *
 * @param parentKind what kind of parent
 * @param parentId the parent
 * @param name its name
 * @param description its description
 * @param propertyType its type
 * @param cardinality its cardinality
 * @param usage its usage
 * @param facetable whether it is facetable
 * @param controlledListId a controlled list to attach; may be null
 */
public record AddPropertyDefinitionMutation(PropertyContainerKind parentKind, UUID parentId, String name, String description,
                                            PropertyType propertyType, PropertyCardinality cardinality, PropertyUsage usage,
                                            boolean facetable, @Nullable UUID controlledListId) implements DefinitionMutation {

    /**
     * A property with no controlled list.
     *
     * @param parentKind what kind of parent
     * @param parentId the parent
     * @param name its name
     * @param description its description
     * @param propertyType its type
     * @param cardinality its cardinality
     * @param usage its usage
     * @param facetable whether it is facetable
     */
    public AddPropertyDefinitionMutation(PropertyContainerKind parentKind, UUID parentId, String name, String description,
                                         PropertyType propertyType, PropertyCardinality cardinality, PropertyUsage usage,
                                         boolean facetable) {
        this(parentKind, parentId, name, description, propertyType, cardinality, usage, facetable, null);
    }
}
