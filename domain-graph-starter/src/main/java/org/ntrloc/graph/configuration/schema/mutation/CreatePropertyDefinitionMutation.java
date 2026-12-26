/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * The payload for one new property (always a leaf) embedded in a larger create -- an item/trait/ link type's initial
 * contents, or a new property group's. Not itself a DefinitionMutation; the standalone form is
 * AddPropertyDefinitionMutation. controlledListId, when given, attaches that existing list as the property is created.
 *
 * @param name its name
 * @param description its description
 * @param propertyType its type
 * @param cardinality its cardinality
 * @param usage its usage
 * @param facetable whether it is facetable
 * @param controlledListId a controlled list to attach; may be null
 */
public record CreatePropertyDefinitionMutation(String name, String description, PropertyType propertyType, PropertyCardinality cardinality,
                                               PropertyUsage usage, boolean facetable, @Nullable UUID controlledListId) {

    /**
     * A property with no controlled list.
     *
     * @param name its name
     * @param description its description
     * @param propertyType its type
     * @param cardinality its cardinality
     * @param usage its usage
     * @param facetable whether it is facetable
     */
    public CreatePropertyDefinitionMutation(String name, String description, PropertyType propertyType, PropertyCardinality cardinality,
                                            PropertyUsage usage, boolean facetable) {
        this(name, description, propertyType, cardinality, usage, facetable, null);
    }
}
