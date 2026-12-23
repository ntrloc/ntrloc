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

public record AdminScalarPropertyDefinitionView(
        UUID id, String name, String description, PropertyType type, PropertyCardinality cardinality,
        PropertyUsage usage, DefinedInView definedIn, UUID controlledListId, boolean facetable
) implements AdminPropertyDefinitionView {

    @Override
    public AdminScalarPropertyDefinitionView withDefinedIn(DefinedInView definedIn) {
        return new AdminScalarPropertyDefinitionView(id, name, description, type, cardinality, usage, definedIn, controlledListId, facetable);
    }
}
