/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.springframework.lang.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The registered binary types, traits, link types and known properties, as one immutable snapshot. Answers what a type
 * has through its supertypes and traits (properties, link perspectives), and which type a mime type is recognized as.
 */
public final class BinarySchema {

    /** The fallback binary type: what anything not recognized is. */
    public static final String UNKNOWN = "unknown";

    private final Map<UUID, BinaryType> typesById;
    private final Map<String, BinaryType> typesByName;
    private final Map<UUID, BinaryTrait> traitsById;
    private final Map<String, BinaryTrait> traitsByName;
    private final List<BinaryPropertyDefinition> properties;
    private final Map<String, BinaryType> typesByMimeType;
    private final Map<UUID, BinaryLinkType> linkTypesById;
    private final Map<UUID, BinaryLinkPerspective> perspectivesById;

    BinarySchema(Collection<BinaryType> types, Collection<BinaryTrait> traits, Collection<BinaryLinkType> linkTypes,
                 Collection<BinaryPropertyDefinition> properties) {
        this.typesById = types.stream().collect(Collectors.toMap(BinaryType::id, Function.identity(), (a, _) -> a, LinkedHashMap::new));
        this.typesByName = types.stream().collect(Collectors.toMap(BinaryType::name, Function.identity()));
        this.traitsById = traits.stream().collect(Collectors.toMap(BinaryTrait::id, Function.identity(), (a, _) -> a, LinkedHashMap::new));
        this.traitsByName = traits.stream().collect(Collectors.toMap(BinaryTrait::name, Function.identity()));
        this.properties = List.copyOf(properties);
        Map<String, BinaryType> byMime = new LinkedHashMap<>();
        types.forEach(type -> type.mimeTypes().forEach(mime -> byMime.put(mime, type)));
        this.typesByMimeType = byMime;
        this.linkTypesById = linkTypes.stream().collect(Collectors.toMap(BinaryLinkType::id, Function.identity(), (a, _) -> a, LinkedHashMap::new));
        this.perspectivesById = linkTypes.stream().flatMap(l -> l.perspectives().stream())
                .collect(Collectors.toMap(BinaryLinkPerspective::id, Function.identity(), (a, _) -> a, LinkedHashMap::new));
    }

    /**
     * Every binary type.
     *
     * @return the types
     */
    public List<BinaryType> types() {
        return List.copyOf(typesById.values());
    }

    /**
     * A binary type, by name.
     *
     * @param name its name
     * @return the type, or empty
     */
    public Optional<BinaryType> type(String name) {
        return Optional.ofNullable(typesByName.get(name));
    }

    /**
     * A binary type, by id.
     *
     * @param id its id
     * @return the type, or empty
     */
    public Optional<BinaryType> type(UUID id) {
        return Optional.ofNullable(typesById.get(id));
    }

    /**
     * Every binary trait.
     *
     * @return the traits
     */
    public List<BinaryTrait> traits() {
        return List.copyOf(traitsById.values());
    }

    /**
     * A binary trait, by name.
     *
     * @param name its name
     * @return the trait, or empty
     */
    public Optional<BinaryTrait> trait(String name) {
        return Optional.ofNullable(traitsByName.get(name));
    }

    /**
     * Every binary link type.
     *
     * @return the link types
     */
    public List<BinaryLinkType> linkTypes() {
        return List.copyOf(linkTypesById.values());
    }

    /**
     * A binary link type.
     *
     * @param id its id
     * @return the link type, or empty
     */
    public Optional<BinaryLinkType> linkType(UUID id) {
        return Optional.ofNullable(linkTypesById.get(id));
    }

    /**
     * A binary link perspective.
     *
     * @param id its id
     * @return the perspective, or empty
     */
    public Optional<BinaryLinkPerspective> perspective(UUID id) {
        return Optional.ofNullable(perspectivesById.get(id));
    }

    /**
     * The link type a perspective belongs to.
     *
     * @param perspective the perspective
     * @return its link type
     */
    public BinaryLinkType linkTypeOf(BinaryLinkPerspective perspective) {
        return linkTypesById.get(perspective.linkId());
    }

    /**
     * Every known property, of every type, trait and link type.
     *
     * @return the properties
     */
    public List<BinaryPropertyDefinition> properties() {
        return properties;
    }

    /**
     * The type and its supertypes, nearest first.
     *
     * @param type the type
     * @return its lineage
     */
    public List<BinaryType> lineage(BinaryType type) {
        List<BinaryType> lineage = new ArrayList<>();
        for (BinaryType t = type; t != null; t = t.supertypeId() == null ? null : typesById.get(t.supertypeId())) {
            lineage.add(t);
        }
        return lineage;
    }

    /**
     * Whether {@code type} is {@code ancestor} or one of its subtypes.
     *
     * @param type the type
     * @param ancestor the possible ancestor
     * @return whether it is
     */
    public boolean isA(BinaryType type, BinaryType ancestor) {
        return lineage(type).stream().anyMatch(t -> t.id().equals(ancestor.id()));
    }

    /**
     * The traits a type has: its own and its supertypes'.
     *
     * @param type the type
     * @return the traits
     */
    public List<BinaryTrait> traitsOf(BinaryType type) {
        Set<UUID> ids = new LinkedHashSet<>();
        lineage(type).forEach(t -> ids.addAll(t.traitIds()));
        return ids.stream().map(traitsById::get).toList();
    }

    /**
     * The properties a binary of this type is known to have: its type's and supertypes', and its traits'.
     *
     * @param type the type
     * @return the properties
     */
    public List<BinaryPropertyDefinition> propertiesOf(BinaryType type) {
        Set<UUID> typeIds = lineage(type).stream().map(BinaryType::id).collect(Collectors.toSet());
        Set<UUID> traitIds = traitsOf(type).stream().map(BinaryTrait::id).collect(Collectors.toSet());
        return properties.stream()
                .filter(p -> typeIds.contains(p.parentTypeId()) || traitIds.contains(p.parentTraitId()))
                .toList();
    }

    /**
     * A link type's properties.
     *
     * @param linkType the link type
     * @return the properties
     */
    public List<BinaryPropertyDefinition> propertiesOf(BinaryLinkType linkType) {
        return properties.stream().filter(p -> linkType.id().equals(p.parentLinkId())).toList();
    }

    /**
     * The name of the binary type or trait with this id.
     *
     * @param entityId the binary type or trait
     * @return its name, or empty
     */
    public Optional<String> entityName(UUID entityId) {
        return type(entityId).map(BinaryType::name).or(() -> Optional.ofNullable(traitsById.get(entityId)).map(BinaryTrait::name));
    }

    /**
     * Whether binaries of this type are of the type or trait {@code entityId}: it, a subtype, or one with the trait.
     *
     * @param type the type
     * @param entityId the binary type or trait
     * @return whether they are
     */
    public boolean has(BinaryType type, UUID entityId) {
        return lineage(type).stream().anyMatch(t -> t.id().equals(entityId))
                || traitsOf(type).stream().anyMatch(t -> t.id().equals(entityId));
    }

    /**
     * The perspectives binaries of this type see links through: their type's and supertypes', and their traits'.
     *
     * @param type the type
     * @return the perspectives
     */
    public List<BinaryLinkPerspective> perspectivesOf(BinaryType type) {
        return perspectivesById.values().stream().filter(p -> has(type, p.entityId())).toList();
    }

    /**
     * The perspective with this name that binaries of this type see links through.
     *
     * @param type the type
     * @param name the perspective's name
     * @return the perspective, or empty
     */
    public Optional<BinaryLinkPerspective> perspective(BinaryType type, String name) {
        return perspectivesOf(type).stream().filter(p -> p.name().equals(name)).findFirst();
    }

    /**
     * A trait's own properties.
     *
     * @param trait the trait
     * @return the properties
     */
    public List<BinaryPropertyDefinition> propertiesOf(BinaryTrait trait) {
        return properties.stream().filter(p -> trait.id().equals(p.parentTraitId())).toList();
    }

    /**
     * The binary type content of this mime type is: the type claiming it exactly, else the one claiming its
     * wildcard ({@code image/*}), else {@link #UNKNOWN}. Parameters ({@code ; charset=...}) and case are ignored.
     *
     * @param mimeType the mime type; may be null
     * @return the type
     */
    public BinaryType recognize(@Nullable String mimeType) {
        if (mimeType != null) {
            String base = mimeType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
            BinaryType exact = typesByMimeType.get(base);
            if (exact != null) return exact;
            int slash = base.indexOf('/');
            if (slash > 0) {
                BinaryType wildcard = typesByMimeType.get(base.substring(0, slash) + "/*");
                if (wildcard != null) return wildcard;
            }
        }
        return fallbackType();
    }

    /**
     * The type of content no other type claims.
     *
     * @return the type
     */
    public BinaryType fallbackType() {
        return type(UNKNOWN).orElseThrow(() -> new IllegalStateException("The fallback binary type '" + UNKNOWN + "' isn't registered"));
    }
}
