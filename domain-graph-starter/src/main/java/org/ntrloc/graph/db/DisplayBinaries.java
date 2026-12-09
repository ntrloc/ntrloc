package org.ntrloc.graph.db;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.db.partition.binary.BinaryStore;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;
import org.ntrloc.graph.projection.DisplayBinary;
import org.ntrloc.graph.projection.ProjectedItem;
import org.ntrloc.graph.projection.ProjectedLink;
import org.ntrloc.graph.projection.ProjectionResult;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

// An item's display binary (SetDisplayBinaryMutation): its type's display binary property -- its own setting, or its
// nearest supertype's -- read off the item's projected properties, for every item in a projection, at the top or
// reached through links. Worked out only for a projection that asks (ProjectionSpec.includeDisplayBinary). Taken from
// what was projected, so it follows the same read grants (a binary the caller can't read was never projected), and, for
// items held in another domain, the values their source gave (with urls pointing through this domain). Runs after
// proxies are resolved. A projection asking for only some top-level properties is widened (widen) to load display
// binary properties it left out, which are taken back out of what it returns; one asking for only parts of a display
// binary property (say its length) gets its mime type looked up, since its slice may not hold one. An item held in
// another domain whose type here sets none keeps the one its source named (ProxyResolver's displayBinary), since a lent
// type's copy here doesn't carry the setting.
@Component
public class DisplayBinaries {

    private final SchemaService schemaService;
    private final BinaryStore binaryStore;

    public DisplayBinaries(SchemaService schemaService, BinaryStore binaryStore) {
        this.schemaService = schemaService;
        this.binaryStore = binaryStore;
    }

    /**
     * What a projection asking for these top-level properties must load to find its display binaries (null: everything,
     * so nothing to add), and which of them it added: add takes those back out of what it returns.
     */
    public record Widening(@Nullable List<String> properties, Set<String> added) {
        public static final Widening NONE = new Widening(null, Set.of());
    }

    public Widening widen(@Nullable List<String> requested) {
        if (requested == null) return Widening.NONE;
        AdminSchemaView schema = schemaService.getAdminSchema();
        Set<String> added = new LinkedHashSet<>();
        schema.items().forEach(type -> propertyName(schema, type.name())
                .filter(name -> requested.stream().noneMatch(r -> r.equals(name) || r.startsWith(name + ".")))
                .ifPresent(added::add));
        if (added.isEmpty()) return new Widening(requested, Set.of());
        List<String> properties = new ArrayList<>(requested);
        properties.addAll(added);
        return new Widening(properties, added);
    }

    public Optional<ProjectedItem> add(Optional<ProjectedItem> item, Widening widening) {
        Map<String, Optional<String>> byType = new HashMap<>();
        AdminSchemaView schema = schemaService.getAdminSchema();
        return item.map(found -> add(found, schema, byType)).map(found -> withMimeTypes(List.of(found)).getFirst())
                .map(found -> narrowed(found, widening));
    }

    public ProjectionResult add(ProjectionResult result, Widening widening) {
        Map<String, Optional<String>> byType = new HashMap<>();
        AdminSchemaView schema = schemaService.getAdminSchema();
        List<ProjectedItem> items = withMimeTypes(result.items().stream().map(item -> add(item, schema, byType)).toList());
        return new ProjectionResult(items.stream().map(item -> narrowed(item, widening)).toList(),
                result.totalCount(), result.facetedCount(), result.facets(), result.stateMachineFacets());
    }

    // Takes out what widen added. Only from a top-level item held here: properties() narrows nothing else, and an item
    // held in another domain carries what its source lent whatever was asked.
    private static ProjectedItem narrowed(ProjectedItem item, Widening widening) {
        if (widening.added().isEmpty() || item.proxy() != null || widening.added().stream().noneMatch(item.properties()::containsKey)) return item;
        Map<String, Object> properties = new LinkedHashMap<>(item.properties());
        properties.keySet().removeAll(widening.added());
        return item.withProperties(properties);
    }

    // A display binary read off a slice of its property (one asking for, say, only its length) may have no mime type;
    // those held here get theirs from the binary store, in one lookup.
    private List<ProjectedItem> withMimeTypes(List<ProjectedItem> items) {
        Set<UUID> missing = new HashSet<>();
        items.forEach(item -> missingMimeTypes(item, missing));
        if (missing.isEmpty()) return items;
        Map<UUID, String> mimeTypes = new HashMap<>();
        binaryStore.getBinaryProperties(missing).forEach((id, binary) -> {
            if (binary.mimeType() != null) mimeTypes.put(id, binary.mimeType());
        });
        return mimeTypes.isEmpty() ? items : items.stream().map(item -> withMimeTypes(item, mimeTypes)).toList();
    }

    private static void missingMimeTypes(ProjectedItem item, Set<UUID> acc) {
        DisplayBinary display = item.displayBinary();
        if (display != null && display.mimeType() == null && item.proxy() == null) {
            try {
                acc.add(UUID.fromString(display.id()));
            } catch (IllegalArgumentException ignored) {
                // not an id this domain's binary store could know
            }
        }
        item.links().values().forEach(list -> list.forEach(link -> missingMimeTypes(link.item(), acc)));
    }

    private static ProjectedItem withMimeTypes(ProjectedItem item, Map<UUID, String> mimeTypes) {
        Map<String, List<ProjectedLink>> links = new LinkedHashMap<>();
        item.links().forEach((name, list) -> links.put(name, list.stream().map(link -> link.withItem(withMimeTypes(link.item(), mimeTypes))).toList()));
        DisplayBinary display = item.displayBinary();
        if (display != null && display.mimeType() == null && item.proxy() == null) {
            String mimeType = mimeTypes.get(UUID.fromString(display.id()));
            if (mimeType != null) display = new DisplayBinary(display.id(), mimeType, display.url());
        }
        return item.withDisplayBinary(display, links);
    }

    private ProjectedItem add(ProjectedItem item, AdminSchemaView schema, Map<String, Optional<String>> byType) {
        Map<String, List<ProjectedLink>> links = new LinkedHashMap<>();
        item.links().forEach((name, list) -> links.put(name, list.stream().map(link -> link.withItem(add(link.item(), schema, byType))).toList()));
        DisplayBinary display = byType.computeIfAbsent(item.itemType(), type -> propertyName(schema, type))
                .map(name -> binaryOf(item.properties().get(name))).orElse(item.proxy() == null ? null : item.displayBinary());
        return item.withDisplayBinary(display, links);
    }

    /** The display binary given by the named property's value among these, if it holds one. */
    public static @Nullable DisplayBinary of(Map<String, Object> properties, @Nullable String propertyName) {
        return propertyName == null ? null : binaryOf(properties.get(propertyName));
    }

    /** The type's display binary property, by name: its own setting, or its nearest supertype's. */
    public Optional<String> propertyName(String typeName) {
        return propertyName(schemaService.getAdminSchema(), typeName);
    }

    private static Optional<String> propertyName(AdminSchemaView schema, String typeName) {
        Map<UUID, AdminItemDefinitionView> byId = new HashMap<>();
        schema.items().forEach(t -> byId.put(t.id(), t));
        AdminItemDefinitionView type = schema.items().stream().filter(t -> t.name().equals(typeName)).findFirst().orElse(null);
        AdminItemDefinitionView owner = type;
        while (owner != null && owner.displayBinaryPropertyId() == null) {
            owner = owner.supertypeId() == null ? null : byId.get(owner.supertypeId());
        }
        if (type == null || owner == null) return Optional.empty();
        UUID propertyId = owner.displayBinaryPropertyId();
        return type.properties().stream().filter(p -> p.id().equals(propertyId)).map(p -> p.name()).findFirst();
    }

    private static @Nullable DisplayBinary binaryOf(@Nullable Object value) {
        if (value instanceof List<?> list) return list.isEmpty() ? null : binaryOf(list.getFirst());
        if (value instanceof Map<?, ?> map && map.get("id") instanceof String id && map.get("url") instanceof String url) {
            return new DisplayBinary(id, map.get("mimeType") instanceof String mimeType ? mimeType : null, url);
        }
        return null;
    }
}
