/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.projection;

import org.ntrloc.graph.inventory.binary.BinaryRecord;
import org.ntrloc.graph.inventory.binary.BinaryProjectionRecords.BinaryLinkProjectionRecord;
import org.ntrloc.graph.inventory.binary.BinaryProjectionRecords.BinaryProjectionRecord;
import org.ntrloc.graph.configuration.schema.binarytype.BinarySchema;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryType;
import org.springframework.lang.Nullable;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Turns records into projected binaries: names for ids, the binary's own facts, and the properties asked for. */
record BinaryAssembly(BinarySchema schema, Map<UUID, BinaryRecord> binaries) {

    /** The groups of what extraction found, beside the declared properties (ProjectedBinary.properties). */
    static final List<String> GROUPS = List.of(BinaryRecord.EXTRACTED, BinaryRecord.CALCULATED);

    ProjectedBinary binary(BinaryProjectionRecord projected, @Nullable List<String> selection,
                           @Nullable Map<String, BinaryBinaryLinkProjectionSpec> requestedLinks) {
        BinaryRecord binary = binaries.get(projected.binaryId());
        Map<String, Object> properties = new LinkedHashMap<>();
        schema.properties().stream()
                .filter(p -> projected.properties().containsKey(p.id()))
                .filter(p -> selection == null || selection.contains(p.name()))
                .forEach(p -> properties.put(p.name(), projected.properties().get(p.id())));
        Map<String, Object> fields = binary.metadata() == null ? Map.of() : binary.metadata();
        for (String group : GROUPS) {
            Map<String, Object> found = selection == null ? asMap(fields.get(group)) : selected(fields, group, selection);
            if (!found.isEmpty()) properties.put(group, found);
        }

        Map<String, List<ProjectedBinaryBinaryLink>> links = new LinkedHashMap<>();
        projected.links().forEach((name, followed) -> {
            BinaryBinaryLinkProjectionSpec level = requestedLinks == null ? null : requestedLinks.get(name);
            links.put(name, followed.stream()
                    .map(link -> link(link, level == null ? null : level.properties(), level == null ? null : level.links()))
                    .toList());
        });
        return new ProjectedBinary(projected.binaryId(), schema.type(projected.binaryTypeId()).map(BinaryType::name).orElse(BinarySchema.UNKNOWN),
                binary.mimeType(), binary.length(), new ProjectedBinary.Hash(binary.sha256(), binary.md5()), null,
                ProjectedBinaryProvenance.of(binary.provenance()), binary.createdAt(), properties, links);
    }

    private ProjectedBinaryBinaryLink link(BinaryLinkProjectionRecord link, @Nullable List<String> selection,
                                     @Nullable Map<String, BinaryBinaryLinkProjectionSpec> nested) {
        Map<String, Object> properties = new LinkedHashMap<>();
        schema.linkType(link.linkTypeId()).ifPresent(linkType -> schema.propertiesOf(linkType).stream()
                .filter(p -> link.properties().containsKey(p.id()))
                .forEach(p -> properties.put(p.name(), link.properties().get(p.id()))));
        return new ProjectedBinaryBinaryLink(link.linkId(), properties, link.createdAt(),
                binary(link.target(), selection, nested == null ? Map.of() : nested));
    }

    /** What the selection names in one group of the fields: the whole group, or each path in it, nested as found. */
    private static Map<String, Object> selected(Map<String, Object> fields, String group, List<String> selection) {
        if (selection.contains(group)) return asMap(fields.get(group));
        Map<String, Object> found = new LinkedHashMap<>();
        // Shorter paths first, so a path inside one selected whole finds it there.
        for (String path : selection.stream().sorted(Comparator.comparingInt(String::length)).toList()) {
            if (!path.startsWith(group + ".")) continue;
            String[] segments = path.substring(group.length() + 1).split("\\.");
            Object value = fields.get(group);
            for (String segment : segments) value = value instanceof Map<?, ?> map ? map.get(segment) : null;
            if (value != null) put(found, segments, value);
        }
        return found;
    }

    /** Into the tree at the path, copying what's on the way; what's there already stays. */
    private static void put(Map<String, Object> into, String[] segments, Object value) {
        Map<String, Object> node = into;
        for (int i = 0; i < segments.length - 1; i++) {
            Object child = node.get(segments[i]);
            if (child != null && !(child instanceof Map<?, ?>)) return;
            Map<String, Object> copy = new LinkedHashMap<>(asMap(child));
            node.put(segments[i], copy);
            node = copy;
        }
        node.merge(segments[segments.length - 1], value, (old, _) -> old);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(@Nullable Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }
}
