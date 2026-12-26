/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.projection;

import org.ntrloc.graph.inventory.binary.BinaryProjectionRecords;
import org.ntrloc.graph.inventory.binary.BinaryQueryExecutor;
import org.ntrloc.graph.inventory.binary.BinaryStoreReader;
import org.ntrloc.graph.inventory.binary.ExplicitBinaryProjection;
import org.ntrloc.graph.inventory.binary.BinaryProjectionRecords.BinaryProjectionRecord;
import org.ntrloc.graph.inventory.binary.ExplicitBinaryProjection.LinkLevel;
import org.ntrloc.graph.inventory.binary.ExplicitBinaryProjection.Sort;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryLinkPerspective;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryLinkType;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryPropertyDefinition;
import org.ntrloc.graph.configuration.schema.binarytype.BinarySchema;
import org.ntrloc.graph.configuration.schema.binarytype.BinarySchemaService;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTrait;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryType;
import org.ntrloc.graph.sql.Page;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Resolves a {@link BinaryProjectionSpec} against the binary schema into an {@link ExplicitBinaryProjection}, has
 * {@link BinaryQueryExecutor} project it, and assembles the records into {@link ProjectedBinary}s: names, content facts,
 * provenance and properties. The binary counterpart of the item side's ItemProjectionEngine.
 */
@Component
public class BinaryProjectionEngine {

    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 500;

    private final BinarySchemaService schemaService;
    private final BinaryQueryExecutor executor;
    private final BinaryStoreReader store;

    BinaryProjectionEngine(BinarySchemaService schemaService, BinaryQueryExecutor executor, BinaryStoreReader store) {
        this.schemaService = schemaService;
        this.executor = executor;
        this.store = store;
    }

    /**
     * Projects the binaries in scope.
     *
     * @param scope the binaries that may be returned at the top level
     * @param spec the projection
     * @return the page of binaries
     */
    public BinaryProjectionResult project(Set<UUID> scope, BinaryProjectionSpec spec) {
        BinarySchema schema = schemaService.schema();
        Root root = root(schema, spec);
        checkSelection(spec.properties(), root.types().stream().flatMap(t -> schema.propertiesOf(t).stream()).toList());

        int offset = spec.offset() == null || spec.offset() < 0 ? 0 : spec.offset();
        int limit = spec.limit() == null ? DEFAULT_LIMIT : Math.clamp(spec.limit(), 1, MAX_LIMIT);
        return project(schema, root, scope, spec, new Page(offset, limit));
    }

    /**
     * Every binary in scope, of any binary type, by id, with the properties and binary links asked for: what an item's
     * binary links lead to, read for a page of items at once.
     *
     * @param scope the binaries
     * @param properties the properties to return; null for all
     * @param links the binary links to follow; null for none
     * @return the binaries, by id
     */
    public Map<UUID, ProjectedBinary> each(Set<UUID> scope, @Nullable List<String> properties, @Nullable Map<String, BinaryBinaryLinkProjectionSpec> links) {
        if (scope.isEmpty()) return Map.of();
        BinarySchema schema = schemaService.schema();
        BinaryProjectionSpec spec = new BinaryProjectionSpec(null, null, properties, null, null, null, null, null, links);
        Root root = root(schema, spec);
        checkSelection(properties, schema.properties().stream().filter(p -> p.parentLinkId() == null).toList());
        return project(schema, root, scope, spec, new Page(0, scope.size())).binaries().stream()
                .collect(Collectors.toMap(ProjectedBinary::binaryId, Function.identity()));
    }

    private BinaryProjectionResult project(BinarySchema schema, Root root, Set<UUID> scope, BinaryProjectionSpec spec, Page page) {
        Map<String, BinaryPropertyDefinition> properties = byName(root.properties());
        // Binary links are followed only where asked for.
        List<LinkLevel> links = spec.links() == null ? List.of() : levels(schema, root.types(), spec.links());
        ExplicitBinaryProjection explicit = new ExplicitBinaryProjection(
                root.types().stream().map(BinaryType::id).collect(Collectors.toSet()), scope,
                BinaryConditions.condition(spec.filter(), properties, root.name()),
                BinaryConditions.sort(spec.sortField(), spec.sortDirection(), properties, Sort.DEFAULT, root.name()),
                page, links);

        BinaryProjectionRecords records = executor.project(explicit);
        BinaryAssembly assembly = new BinaryAssembly(schema, store.getBinaries(allIds(records.binaries())));
        return new BinaryProjectionResult(records.binaries().stream()
                .map(r -> assembly.binary(r, spec.properties(), spec.links()))
                .toList(), records.total());
    }

    /**
     * What a projection is rooted at: a binary type with its subtypes, every type with a trait, or (neither named)
     * every binary type; and the properties it may filter and sort by, the root's own (none for every type).
     */
    private record Root(String name, List<BinaryType> types, List<BinaryPropertyDefinition> properties) {}

    private static Root root(BinarySchema schema, BinaryProjectionSpec spec) {
        if (spec.binaryTypeName() != null && spec.traitName() != null) {
            throw new IllegalArgumentException("A binary projection names a binary type or a trait, not both");
        }
        if (spec.binaryTypeName() == null && spec.traitName() == null) return new Root("any binary", schema.types(), List.of());
        if (spec.binaryTypeName() != null) {
            BinaryType type = schema.type(spec.binaryTypeName())
                    .orElseThrow(() -> new IllegalArgumentException("No binary type '" + spec.binaryTypeName() + "'"));
            return new Root("binary type '" + type.name() + "'", schema.types().stream().filter(t -> schema.isA(t, type)).toList(),
                    schema.propertiesOf(type));
        }
        BinaryTrait trait = schema.trait(spec.traitName())
                .orElseThrow(() -> new IllegalArgumentException("No binary trait '" + spec.traitName() + "'"));
        return new Root("trait '" + trait.name() + "'", schema.types().stream().filter(t -> schema.has(t, trait.id())).toList(),
                schema.propertiesOf(trait));
    }

    private static List<LinkLevel> levels(BinarySchema schema, Collection<BinaryType> types, Map<String, BinaryBinaryLinkProjectionSpec> requested) {
        List<BinaryLinkPerspective> available = perspectivesOf(schema, types);
        List<LinkLevel> levels = new ArrayList<>();
        requested.forEach((name, level) -> {
            List<BinaryLinkPerspective> named = available.stream().filter(p -> p.name().equals(name)).toList();
            if (named.isEmpty()) throw new IllegalArgumentException("No perspective '" + name + "' here");
            BinaryBinaryLinkProjectionSpec controls = level == null ? BinaryBinaryLinkProjectionSpec.ALL : level;
            for (BinaryLinkPerspective perspective : named) {
                BinaryLinkType linkType = schema.linkTypeOf(perspective);
                List<BinaryType> targets = typesOf(schema, linkType.other(perspective).entityId());
                Map<String, BinaryPropertyDefinition> linkProperties = byName(schema.propertiesOf(linkType));
                String owner = "link '" + name + "'";
                checkSelection(controls.properties(), targets.stream().flatMap(t -> schema.propertiesOf(t).stream()).toList());
                if (controls.limit() != null && controls.limit() < 0) throw new IllegalArgumentException("A link limit can't be negative");
                levels.add(new LinkLevel(name, perspective.id(), linkType.id(),
                        BinaryConditions.condition(controls.filter(), linkProperties, owner),
                        BinaryConditions.sort(controls.sortField(), controls.sortDirection(), linkProperties, Sort.DEFAULT, owner),
                        controls.limit(),
                        controls.links() == null ? List.of() : levels(schema, targets, controls.links())));
            }
        });
        return levels;
    }

    private static List<BinaryLinkPerspective> perspectivesOf(BinarySchema schema, Collection<BinaryType> types) {
        Set<UUID> seen = new HashSet<>();
        return types.stream().flatMap(t -> schema.perspectivesOf(t).stream()).filter(p -> seen.add(p.id())).toList();
    }

    /** The binary types that are the type, or have the trait, with this id. */
    private static List<BinaryType> typesOf(BinarySchema schema, UUID entityId) {
        return schema.types().stream().filter(t -> schema.has(t, entityId)).toList();
    }

    /** A declared property's name must be one the binaries can have; a group, or a path in one, may name anything. */
    private static void checkSelection(@Nullable List<String> selection, Collection<BinaryPropertyDefinition> declared) {
        if (selection == null) return;
        Set<String> names = declared.stream().map(BinaryPropertyDefinition::name).collect(Collectors.toSet());
        for (String path : selection) {
            String first = path.split("\\.", 2)[0];
            if (BinaryAssembly.GROUPS.contains(first) || names.contains(path)) continue;
            throw new IllegalArgumentException("'" + path + "' is neither a property declared here nor in " + BinaryAssembly.GROUPS);
        }
    }

    private static Map<String, BinaryPropertyDefinition> byName(Collection<BinaryPropertyDefinition> properties) {
        return properties.stream().collect(Collectors.toMap(BinaryPropertyDefinition::name, Function.identity(), (a, _) -> a));
    }


    private static Set<UUID> allIds(List<BinaryProjectionRecord> records) {
        Set<UUID> ids = new HashSet<>();
        records.forEach(r -> collectIds(r, ids));
        return ids;
    }

    private static void collectIds(BinaryProjectionRecord projected, Set<UUID> into) {
        into.add(projected.binaryId());
        projected.links().values().forEach(links -> links.forEach(link -> collectIds(link.target(), into)));
    }
}
