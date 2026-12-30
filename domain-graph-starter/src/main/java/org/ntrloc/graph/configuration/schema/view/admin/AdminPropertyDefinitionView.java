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
 * A property is always a leaf that carries a value, and the only thing a grant can target. Structure is
 * AdminPropertyGroupView's job -- a separate kind of schema node, deliberately not a variant of this one, so nothing
 * that takes a property can ever be handed a group by accident. withDefinedIn lets the trait/supertype
 * inheritance-tagging walk in SchemaContentResolver copy one.
 */
public sealed interface AdminPropertyDefinitionView permits AdminScalarPropertyDefinitionView {

    /**
     * The property's id.
     *
     * @return the id
     */
    UUID id();

    /**
     * Its name.
     *
     * @return the name
     */
    String name();

    /**
     * Its description.
     *
     * @return the description
     */
    String description();

    /**
     * Its type.
     *
     * @return the type
     */
    PropertyType type();

    /**
     * Its cardinality.
     *
     * @return the cardinality
     */
    PropertyCardinality cardinality();

    /**
     * Its usage.
     *
     * @return the usage
     */
    PropertyUsage usage();

    /**
     * Where it's inherited from; null for its owner's own.
     *
     * @return where
     */
    DefinedInView definedIn();

    /**
     * Its controlled list, if it has one.
     *
     * @return the list's id, or null
     */
    UUID controlledListId();

    /**
     * Admin-declared opt-in, separate from (and gated by) structural eligibility -- see usableAsFacet.
     *
     * @return whether it's facetable
     */
    boolean facetable();

    /**
     * Whether its values may be counted: declared facetable, single-valued, and a boolean or backed by a controlled
     * list. Nothing else is ever counted.
     *
     * @return whether it's usable as a facet
     */
    default boolean usableAsFacet() {
        if (!facetable() || cardinality() != PropertyCardinality.SINGLE) return false;
        return type() == PropertyType.BOOLEAN || controlledListId() != null;
    }

    /**
     * The same property, inherited from elsewhere.
     *
     * @param definedIn where from
     * @return the property
     */
    AdminPropertyDefinitionView withDefinedIn(DefinedInView definedIn);
}
