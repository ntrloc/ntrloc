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

// A property is always a leaf that carries a value, and the only thing a grant can target.
// Structure is AdminPropertyGroupView's job -- a separate kind of schema node, deliberately not a
// variant of this one, so nothing that takes a property can ever be handed a group by accident.
// withDefinedIn lets the trait/supertype inheritance-tagging walk in SchemaContentResolver copy one.
public sealed interface AdminPropertyDefinitionView permits AdminScalarPropertyDefinitionView {

    UUID id();

    String name();

    String description();

    PropertyType type();

    PropertyCardinality cardinality();

    PropertyUsage usage();

    DefinedInView definedIn();

    UUID controlledListId();

    /**
     * Admin-declared opt-in, separate from (and gated by) structural eligibility -- see
     * ItemProjectionEngine.isTermsFacetable.
     */
    boolean facetable();

    AdminPropertyDefinitionView withDefinedIn(DefinedInView definedIn);
}
