/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.view.DefinedInView;

import java.util.UUID;

/**
 * A property, as the schema editor shows it.
 *
 * @param id the property
 * @param name its name
 * @param description its description
 * @param type its type
 * @param cardinality its cardinality
 * @param usage its usage
 * @param definedIn where it's inherited from
 * @param controlledListId its controlled list, if it has one
 * @param facetable whether an admin made it facetable
 */
public record AdminScalarPropertyDefinitionView(
        UUID id, String name, String description, PropertyType type, PropertyCardinality cardinality,
        PropertyUsage usage, DefinedInView definedIn, UUID controlledListId, boolean facetable
) implements AdminPropertyDefinitionView {

    @Override
    public AdminScalarPropertyDefinitionView withDefinedIn(DefinedInView definedIn) {
        return new AdminScalarPropertyDefinitionView(id, name, description, type, cardinality, usage, definedIn, controlledListId, facetable);
    }
}
