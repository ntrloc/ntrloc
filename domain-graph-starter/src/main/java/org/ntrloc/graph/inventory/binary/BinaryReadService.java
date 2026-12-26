/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.ntrloc.graph.inventory.binary.projection.BinaryBinaryLinkProjectionSpec;
import org.ntrloc.graph.inventory.binary.projection.BinaryProjectionEngine;
import org.ntrloc.graph.inventory.binary.projection.BinaryProjectionResult;
import org.ntrloc.graph.inventory.binary.projection.BinaryProjectionSpec;
import org.ntrloc.graph.inventory.binary.projection.ProjectedBinary;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryLinkPerspective;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryLinkType;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryPropertyDefinition;
import org.ntrloc.graph.configuration.schema.binarytype.BinarySchema;
import org.ntrloc.graph.configuration.schema.binarytype.BinarySchemaService;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryType;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The binary subsystem's read surface: everything outside it reads binaries through here, never the store. It doesn't
 * check rights: callers hand it only binaries they may reach.
 */
@Service
public class BinaryReadService {

    private final BinaryStoreReader store;
    private final BinaryBinaryLinkStoreReader links;
    private final BinarySchemaService schema;
    private final BinaryProjectionEngine projections;
    private final BinaryDynamicPropertyRegistrar discovered;

    BinaryReadService(BinaryStoreReader store, BinaryBinaryLinkStoreReader links, BinarySchemaService schema,
                      BinaryProjectionEngine projections, BinaryDynamicPropertyRegistrar discovered) {
        this.store = store;
        this.links = links;
        this.schema = schema;
        this.projections = projections;
        this.discovered = discovered;
    }

    /**
     * The binary types whose binaries are of this binary type or trait, by name: it, its subtypes, or those with the trait.
     *
     * @throws IllegalArgumentException if there's no such binary type or trait
     * @param typeOrTraitName the binary type or trait
     * @return the binary types' ids
     */
    public Set<UUID> typesAccepted(String typeOrTraitName) {
        BinarySchema current = schema.schema();
        UUID entityId = current.type(typeOrTraitName).map(BinaryType::id)
                .or(() -> current.trait(typeOrTraitName).map(t -> t.id()))
                .orElseThrow(() -> new IllegalArgumentException("Unknown binary type or trait: " + typeOrTraitName));
        return current.types().stream().filter(t -> current.has(t, entityId)).map(BinaryType::id).collect(Collectors.toSet());
    }

    /**
     * The discovered properties some binary of this binary type holds now, by path.
     *
     * @throws IllegalArgumentException if there's no such binary type
     * @param binaryTypeName the binary type
     * @return the properties
     */
    public List<DiscoveredBinaryProperty> discoveredProperties(String binaryTypeName) {
        BinaryType type = schema.schema().type(binaryTypeName)
                .orElseThrow(() -> new IllegalArgumentException("Unknown binary type: " + binaryTypeName));
        return discovered.of(type.id());
    }

    /**
     * Projects the binaries in {@code scope}: the caller has already decided they may be reached; the binaries their
     * links lead to may be too. Their urls are left for the caller to set (ProjectedBinary.withUrls), as only it knows
     * what holds them.
     *
     * @throws IllegalArgumentException if the spec names a type, trait, property or perspective there isn't, or a
     *                                  value its property can't have
     * @param scope the binaries that may be returned at the top level
     * @param spec the projection
     * @return the page of binaries
     */
    public BinaryProjectionResult project(Set<UUID> scope, BinaryProjectionSpec spec) {
        return projections.project(scope, spec);
    }

    /**
     * Every binary in scope, of any binary type, by id, with the properties and binary links asked for (urls unset).
     *
     * @param scope the binaries
     * @param properties the properties to return; null for all
     * @param links the binary links to follow; null for none
     * @return the binaries, by id
     */
    public Map<UUID, ProjectedBinary> each(Set<UUID> scope, @Nullable List<String> properties,
                                           @Nullable Map<String, BinaryBinaryLinkProjectionSpec> links) {
        return projections.each(scope, properties, links);
    }

    /**
     * Whether {@code binaryId} is {@code rootId}, or a binary reached from it through binary links, at any depth: what an item
     * holding the root may fetch through it.
     *
     * @param rootId the root
     * @param binaryId the binary
     * @return whether the root reaches it
     */
    public boolean reaches(UUID rootId, UUID binaryId) {
        return rootId.equals(binaryId) || links.reachable(rootId).contains(binaryId);
    }

    /**
     * A binary.
     *
     * @param id the binary's id
     * @return the binary, or empty
     */
    public Optional<BinaryRecord> binary(UUID id) {
        return store.getBinary(id);
    }

    /**
     * The binaries with these ids; ids with no binary are left out.
     *
     * @param ids the binaries' ids
     * @return the binaries, by id
     */
    public Map<UUID, BinaryRecord> binaries(Collection<UUID> ids) {
        return store.getBinaries(ids);
    }

    /**
     * A binary's type, by name.
     *
     * @param binaryId the binary
     * @return its type's name, or empty
     */
    public Optional<String> typeName(UUID binaryId) {
        return store.getBinary(binaryId).flatMap(b -> schema.schema().type(b.binaryTypeId())).map(BinaryType::name);
    }

    /**
     * One of a binary's links to another, from its side: through which perspective, to which binary, through which of its perspectives.
     *
     * @param linkId the link
     * @param perspective the perspective it's seen through, from this binary
     * @param otherBinaryId the binary at the other end
     * @param otherPerspective the perspective it's seen through from there
     * @param properties the link's properties, by name
     */
    public record LinkFrom(UUID linkId, String perspective, UUID otherBinaryId, String otherPerspective, Map<String, Object> properties) {
    }

    /**
     * Every link a binary has to other binaries, through each of its perspectives. Empty if there's no such binary.
     *
     * @param binaryId the binary
     * @return its links
     */
    public List<LinkFrom> linksOf(UUID binaryId) {
        BinaryRecord binary = store.getBinary(binaryId).orElse(null);
        if (binary == null) return List.of();
        BinarySchema current = schema.schema();
        BinaryType type = current.type(binary.binaryTypeId()).orElseThrow();
        List<LinkFrom> all = new java.util.ArrayList<>();
        for (BinaryLinkPerspective perspective : current.perspectivesOf(type)) {
            String other = current.linkTypeOf(perspective).other(perspective).name();
            links(binaryId, perspective.name()).forEach(l -> all.add(new LinkFrom(l.id(), perspective.name(), l.otherBinaryId(), other, l.properties())));
        }
        return all;
    }

    /**
     * A binary's content.
     *
     * @param id the binary's id
     * @return the content, or empty
     * @throws IOException when it can't be read
     */
    public Optional<BinaryContentStream> content(UUID id) throws IOException {
        return store.retrieve(id);
    }

    /**
     * The binary's known properties, by name: those its type has and extraction found.
     *
     * @param binaryId the binary
     * @return its known properties, by name
     */
    public Map<String, Object> knownProperties(UUID binaryId) {
        Map<UUID, Object> byId = store.knownProperties(binaryId);
        Map<String, Object> byName = new LinkedHashMap<>();
        schema.schema().properties().stream()
                .filter(p -> byId.containsKey(p.id()))
                .forEach(p -> byName.put(p.name(), byId.get(p.id())));
        return byName;
    }

    /**
     * The links a binary sees through one of its perspectives, oldest first: {@code links(video, "keyframes")}. Empty
     * if there's no such binary.
     *
     * @throws IllegalArgumentException if the binary's type has no such perspective
     * @param binaryId the binary
     * @param perspectiveName the perspective
     * @return the links
     */
    public List<BinaryBinaryLinkRecord> links(UUID binaryId, String perspectiveName) {
        BinaryRecord binary = store.getBinary(binaryId).orElse(null);
        if (binary == null) return List.of();
        BinarySchema current = schema.schema();
        BinaryType type = current.type(binary.binaryTypeId()).orElseThrow();
        BinaryLinkPerspective perspective = current.perspective(type, perspectiveName).orElseThrow(() ->
                new IllegalArgumentException("Binary type '" + type.name() + "' has no perspective '" + perspectiveName + "'"));
        BinaryLinkType linkType = current.linkTypeOf(perspective);
        Map<UUID, String> names = current.propertiesOf(linkType).stream()
                .collect(Collectors.toMap(BinaryPropertyDefinition::id, BinaryPropertyDefinition::name));
        return links.links(binaryId, perspective.id(), linkType.id()).stream()
                .map(link -> {
                    Map<String, Object> properties = new LinkedHashMap<>();
                    link.properties().forEach((id, value) -> {
                        if (names.containsKey(id)) properties.put(names.get(id), value);
                    });
                    return new BinaryBinaryLinkRecord(link.id(), link.otherBinaryId(), properties, link.createdAt());
                })
                .toList();
    }
}
