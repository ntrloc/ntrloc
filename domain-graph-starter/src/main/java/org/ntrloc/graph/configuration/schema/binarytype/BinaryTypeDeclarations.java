/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.springframework.lang.Nullable;

import java.util.List;

/**
 * Binary types, traits and links that the core or a module declares. Each declaring component is a bean implementing this;
 * {@link BinaryTypeRegistrar} writes all of them to the registry at startup. Declarations refer to each other by
 * name, across beans too: a module's type can have a core type as its supertype.
 */
public interface BinaryTypeDeclarations {

    List<Type> types();

    default List<Trait> traits() {
        return List.of();
    }

    default List<Link> links() {
        return List.of();
    }

    /**
     * A binary type. {@code mimeTypes} are what it's recognized by: exact ({@code application/pdf}) or a wildcard
     * subtype ({@code image/*}). An abstract type is never recognized, so it claims none.
     */
    record Type(String name, String description, @Nullable String supertype, boolean isAbstract,
                List<String> mimeTypes, List<String> traits, List<Property> properties) {

        public Type {
            mimeTypes = List.copyOf(mimeTypes);
            traits = List.copyOf(traits);
            properties = List.copyOf(properties);
        }
    }

    record Trait(String name, String description, List<Property> properties) {

        public Trait {
            properties = List.copyOf(properties);
        }
    }

    /**
     * A link between binaries, as item links are: one perspective if it's symmetric (both ends call it the same), else
     * two, one per side. A link has no name of its own; it's known by its perspectives.
     */
    record Link(List<Perspective> perspectives, List<Property> properties) {

        public Link {
            perspectives = List.copyOf(perspectives);
            properties = List.copyOf(properties);
        }
    }

    /**
     * One side of a link: what binaries of type or trait {@code on} (and its subtypes) call it, and how many such
     * links each may have.
     */
    record Perspective(String on, String name, String description, int minCardinality, @Nullable Integer maxCardinality) {}

    /**
     * A property known in advance for a binary type or trait, or a link's property. Only a link's property can be
     * {@link PropertyUsage#REQUIRED}: a binary's known properties are what extraction managed to observe.
     */
    record Property(String name, String description, PropertyType type, PropertyUsage usage) {

        public Property(String name, String description, PropertyType type) {
            this(name, description, type, PropertyUsage.OPTIONAL);
        }
    }
}
