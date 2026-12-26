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

    /**
     * The binary types declared.
     *
     * @return the types
     */
    List<Type> types();

    /**
     * The binary traits declared.
     *
     * @return the traits
     */
    default List<Trait> traits() {
        return List.of();
    }

    /**
     * The binary links declared.
     *
     * @return the links
     */
    default List<Link> links() {
        return List.of();
    }

    /**
     * A binary type. {@code mimeTypes} are what it's recognized by: exact ({@code application/pdf}) or a wildcard
     * subtype ({@code image/*}). An abstract type is never recognized, so it claims none.
     *
     * @param name its name
     * @param description its description
     * @param supertype its supertype, by name
     * @param isAbstract whether it's abstract
     * @param mimeTypes what it's recognized by
     * @param traits its traits, by name
     * @param properties its known properties
     */
    record Type(String name, String description, @Nullable String supertype, boolean isAbstract,
                List<String> mimeTypes, List<String> traits, List<Property> properties) {

        /** Copies the lists. */
        public Type {
            mimeTypes = List.copyOf(mimeTypes);
            traits = List.copyOf(traits);
            properties = List.copyOf(properties);
        }
    }

    /**
     * A binary trait.
     *
     * @param name its name
     * @param description its description
     * @param properties its known properties
     */
    record Trait(String name, String description, List<Property> properties) {

        /** Copies the properties. */
        public Trait {
            properties = List.copyOf(properties);
        }
    }

    /**
     * A link between binaries, as item links are: one perspective if it's symmetric (both ends call it the same), else
     * two, one per side. A link has no name of its own; it's known by its perspectives.
     *
     * @param perspectives its perspectives
     * @param properties its properties
     */
    record Link(List<Perspective> perspectives, List<Property> properties) {

        /** Copies the lists. */
        public Link {
            perspectives = List.copyOf(perspectives);
            properties = List.copyOf(properties);
        }
    }

    /**
     * One side of a link: what binaries of type or trait {@code on} (and its subtypes) call it, and how many such
     * links each may have.
     *
     * @param on the binary type or trait, by name
     * @param name what they call the link
     * @param description its description
     * @param minCardinality how many such links each must have
     * @param maxCardinality how many each may have; null for any number
     */
    record Perspective(String on, String name, String description, int minCardinality, @Nullable Integer maxCardinality) {}

    /**
     * A property known in advance for a binary type or trait, or a link's property. Only a link's property can be
     * {@link PropertyUsage#REQUIRED}: a binary's known properties are what extraction managed to observe.
     *
     * @param name its name
     * @param description its description
     * @param type its type
     * @param usage its usage
     */
    record Property(String name, String description, PropertyType type, PropertyUsage usage) {

        /**
         * An optional property.
         *
         * @param name its name
         * @param description its description
         * @param type its type
         */
        public Property(String name, String description, PropertyType type) {
            this(name, description, type, PropertyUsage.OPTIONAL);
        }
    }
}
