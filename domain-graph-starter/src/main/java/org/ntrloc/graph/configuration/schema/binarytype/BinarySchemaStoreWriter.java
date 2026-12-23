/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.springframework.lang.Nullable;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Writes the binary schema registry. Only {@link BinaryTypeRegistrar} uses it. */
interface BinarySchemaStoreWriter {

    /** Holds the registry until the caller's transaction ends, so nodes starting together register one at a time. */
    void lock();

    /** Inserts the trait, or updates the one with this name; returns its id. */
    UUID putTrait(String name, @Nullable String description);

    /** Inserts the type, or updates the one with this name; returns its id. */
    UUID putType(String name, @Nullable String description, boolean isAbstract);

    void setSupertype(UUID typeId, @Nullable UUID supertypeId);

    void replaceTypeTraits(Map<UUID, ? extends Collection<UUID>> traitIdsByType);

    void replaceMimeTypes(Map<String, UUID> typeIdByMimeType);

    /** The link a perspective with this name on this type or trait belongs to, if it's registered. */
    Optional<UUID> linkOf(UUID entityId, String perspectiveName);

    /** Inserts a new link type; returns its id. */
    UUID putLink();

    /** Inserts the perspective, or updates the one with this name on this type or trait; returns its id. */
    UUID putPerspective(UUID linkId, UUID entityId, String name, @Nullable String description, int minCardinality,
                        @Nullable Integer maxCardinality);

    /** What a property belongs to: a binary type, a trait or a link type. */
    record PropertyParent(Kind kind, UUID id) {
        enum Kind { TYPE, TRAIT, LINK }
    }

    /** Inserts the property, or updates the one with this name and parent; returns its id. */
    UUID putProperty(PropertyParent parent, String name, @Nullable String description, PropertyType type, PropertyUsage usage);

    /** Removes every property not among these. */
    void retainProperties(Collection<UUID> propertyIds);
}
