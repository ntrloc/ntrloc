/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.PeeringException;
import org.ntrloc.graph.peering.exchange.RequestSigning;
import org.ntrloc.graph.configuration.peering.OutboundRelationshipRecord;
import org.ntrloc.graph.configuration.peering.PeeringLendingService;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.inventory.item.CategorySource;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.inventory.item.projection.DisplayBinaries;
import org.ntrloc.graph.inventory.lang.AndPredicate;
import org.ntrloc.graph.inventory.lang.LinkPredicate;
import org.ntrloc.graph.inventory.lang.LinkedItemPredicate;
import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.DisplayBinary;
import org.ntrloc.graph.inventory.item.projection.lang.LinkProjectionSpec;
import org.ntrloc.graph.inventory.lang.NotPredicate;
import org.ntrloc.graph.inventory.lang.OrPredicate;
import org.ntrloc.graph.inventory.lang.Predicate;
import org.ntrloc.graph.inventory.lang.PropertyExistencePredicate;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.ntrloc.graph.inventory.lang.StateValuePredicate;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.item.projection.ItemProjectionEngine;

import tools.jackson.databind.ObjectMapper;

/**
 * Answers lookups and searches, as a relationship's source: only while it's accepted with lookups offered, only for
 * items of types lent with access, and only with the properties their type lends. Links are followed one hop along lent
 * link types; searches may filter and sort on lent properties only.
 */
public class PeeringLookups {

    /** The most items one lookup or search answers. */
    public static final int MAX_ITEMS = 500;

    /**
     * A display binary's content.
     *
     * @param mimeType its mime type
     * @param content its bytes
     */
    public record Binary(String mimeType, byte[] content) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Binary b && mimeType.equals(b.mimeType) && java.util.Arrays.equals(content, b.content);
        }

        @Override
        public int hashCode() {
            return 31 * mimeType.hashCode() + java.util.Arrays.hashCode(content);
        }

        @Override
        public String toString() {
            return "Binary[" + mimeType + ", " + content.length + " bytes]";
        }
    }

    private final PeeringLendingService lendingService;
    private final PeeringRelationshipService store;
    private final PeeringTypeLending lending;
    private final RegisterStoreReader register;
    private final ItemProjectionEngine projections;
    private final SchemaService schemaService;
    private final ObjectMapper objectMapper;
    private final DisplayBinaries displayBinaries;

    /**
     * Creates the lookups.
     *
     * @param store the relationships
     * @param lending what each relationship lends
     * @param register reads items
     * @param projections runs searches
     * @param schemaService reads lent types
     * @param objectMapper reads and writes the bodies
     * @param displayBinaries finds items' display binaries
     * @param lendingService decides what's lent with access
     */
    // Many collaborators by nature (java:S107): answering a target reads the relationship, what it may see, the
    // register and projections.
    @SuppressWarnings("java:S107")
    public PeeringLookups(PeeringRelationshipService store, PeeringTypeLending lending, RegisterStoreReader register, ItemProjectionEngine projections,
                   SchemaService schemaService, ObjectMapper objectMapper, DisplayBinaries displayBinaries, PeeringLendingService lendingService) {
        this.lendingService = lendingService;
        this.displayBinaries = displayBinaries;
        this.store = store;
        this.lending = lending;
        this.register = register;
        this.projections = projections;
        this.schemaService = schemaService;
        this.objectMapper = objectMapper;
    }

    /**
     * Answers a lookup.
     *
     * @param relationshipId the relationship, as sent
     * @param timestamp when the request was signed
     * @param body the lookup
     * @param signature its signature
     * @return the items found
     */
    public Delivery.LookupResult answer(String relationshipId, long timestamp, String body, String signature) {
        OutboundRelationshipRecord relationship = allowed(relationshipId, timestamp, body, signature);
        Delivery.Lookup lookup;
        try {
            lookup = objectMapper.readValue(body, Delivery.Lookup.class);
        } catch (RuntimeException e) {
            throw new PeeringException(400, "Not a lookup");
        }
        if (lookup.itemIds() == null || lookup.itemIds().size() > MAX_ITEMS) {
            throw new PeeringException(400, "A lookup asks for 1 to " + MAX_ITEMS + " items");
        }
        List<String> asked = lookup.links() == null ? List.of() : lookup.links();
        Set<UUID> visible = lendingService.visibleTypes(relationship.relationshipId());
        Map<UUID, Set<String>> followable = lendingService.followable(relationship.relationshipId());
        Map<UUID, Set<String>> lentByType = new HashMap<>();
        Map<String, UUID> typeIds = new HashMap<>();
        schemaService.getAdminSchema().items().forEach(t -> typeIds.put(t.name(), t.id()));

        List<Delivery.LookedUp> found = new ArrayList<>();
        for (UUID id : lookup.itemIds()) {
            Optional<UUID> type = register.findItemTypeId(id);
            if (type.isEmpty() || !visible.contains(type.get())) continue;
            Map<String, LinkProjectionSpec> follow = new LinkedHashMap<>();
            asked.stream().filter(followable.getOrDefault(type.get(), Set.of())::contains).forEach(p -> follow.put(p, new LinkProjectionSpec(null)));
            withDisplayBinaries(projections.projectOne(type.get(), id, follow)).ifPresent(item -> {
                Map<String, List<Delivery.LookedUpLink>> links = new LinkedHashMap<>();
                follow.keySet().forEach(p -> links.put(p, item.links().getOrDefault(p, List.of()).stream()
                        .filter(link -> visible.contains(typeIds.get(link.item().itemType())))
                        .map(link -> {
                            UUID targetType = typeIds.get(link.item().itemType());
                            return new Delivery.LookedUpLink(link.linkId(), link.item().itemId(), targetType,
                                    lent(link.item(), lentByType.computeIfAbsent(targetType, lending::lentPropertyNames)), link.item().displayLabel(),
                                    link.item().displayBinary());
                        }).toList()));
                found.add(new Delivery.LookedUp(item.itemId(), lent(item, lentByType.computeIfAbsent(type.get(), lending::lentPropertyNames)),
                        item.displayLabel(), links, type.get(), item.displayBinary()));
            });
        }
        return new Delivery.LookupResult(found);
    }

    /**
     * Answers a search.
     *
     * @param relationshipId the relationship, as sent
     * @param timestamp when the request was signed
     * @param body the search
     * @param signature its signature
     * @return what the search found
     */
    public Delivery.SearchResult search(String relationshipId, long timestamp, String body, String signature) {
        OutboundRelationshipRecord relationship = allowed(relationshipId, timestamp, body, signature);
        Delivery.Search search;
        try {
            search = objectMapper.readValue(body, Delivery.Search.class);
        } catch (RuntimeException e) {
            throw new PeeringException(400, "Not a search");
        }
        UUID typeId = search.originTypeId();
        if (typeId == null || !lendingService.visibleTypes(relationship.relationshipId()).contains(typeId)) {
            throw new PeeringException(404, "No such type to search");
        }
        String typeName = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElseThrow().name();
        Set<String> lent = lending.lentPropertyNames(typeId);
        if (search.sortField() != null) requireLent(search.sortField(), lent, "sort by");
        if (search.filter() != null) filterNames(search.filter()).forEach(name -> requireLent(name, lent, "filter on"));
        List<String> properties = new ArrayList<>();
        if (search.properties() == null) {
            properties.addAll(lent);
        } else {
            search.properties().forEach(p -> requireLent(p, lent, "ask for"));
            properties.addAll(search.properties());
        }
        var result = projections.project(typeId, new CollectionProjectionSpec(typeName, null, search.sortField(), search.sortDirection(),
                search.filter(), null, null, null, search.offset(), search.limit(), Map.of(), properties, null, null), UserGrantsView.forAdmin());
        if (search.displayBinary()) result = displayBinaries.add(result, UserGrantsView.forAdmin(), CategorySource.Live.INSTANCE, "");
        List<Delivery.LookedUp> items = result.items().stream().map(item -> new Delivery.LookedUp(item.itemId(), lent(item, lent),
                item.displayLabel(), Map.of(), typeId, search.displayBinary() ? item.displayBinary() : null)).toList();
        return new Delivery.SearchResult(items, result.totalCount());
    }

    /** A property path ("sku", "image.length") names a lent property by its first segment. */
    private static void requireLent(String path, Set<String> lent, String doing) {
        String name = path.contains(".") ? path.substring(0, path.indexOf('.')) : path;
        if (!lent.contains(name)) throw new PeeringException(400, "Can't " + doing + " '" + path + "': it isn't lent");
    }

    private static List<String> filterNames(Predicate filter) {
        return switch (filter) {
            case AndPredicate and -> and.predicates().stream().flatMap(p -> filterNames(p).stream()).toList();
            case OrPredicate or -> or.predicates().stream().flatMap(p -> filterNames(p).stream()).toList();
            case NotPredicate not -> filterNames(not.predicate());
            case PropertyExistencePredicate exists -> List.of(exists.propertyName());
            case PropertyValuePredicate value -> List.of(value.propertyName());
            case StateValuePredicate _ -> throw new PeeringException(400, "Can't filter on states: they aren't lent");
            case LinkPredicate _, LinkedItemPredicate _ -> throw new PeeringException(400, "Can't filter through links: they aren't lent");
        };
    }

    /**
     * The item, and the items its links reach, each with its display binary (as an admin sees it: what's visible over
     * the relationship is decided by type, above). Its url is this domain's; the target puts its own in its place.
     */
    private Optional<ProjectedItem> withDisplayBinaries(Optional<ProjectedItem> item) {
        return displayBinaries.add(item, UserGrantsView.forAdmin(), CategorySource.Live.INSTANCE, "");
    }

    /**
     * Answers a request for an item's display binary.
     *
     * @param relationshipId the relationship, as sent
     * @param timestamp when the request was signed
     * @param body the request
     * @param signature its signature
     * @return the binary's content
     */
    public Binary binary(String relationshipId, long timestamp, String body, String signature) {
        OutboundRelationshipRecord relationship = allowed(relationshipId, timestamp, body, signature);
        Delivery.BinaryRequest request;
        try {
            request = objectMapper.readValue(body, Delivery.BinaryRequest.class);
        } catch (RuntimeException e) {
            throw new PeeringException(400, "Not a binary request");
        }
        UUID item = request.itemId();
        UUID type = register.findItemTypeId(item).orElseThrow(() -> new PeeringException(404, "No such item"));
        if (!lendingService.visibleTypes(relationship.relationshipId()).contains(type)) throw new PeeringException(404, "No such item");
        DisplayBinary shown = withDisplayBinaries(projections.projectOne(type, item, Map.of())).map(ProjectedItem::displayBinary).orElse(null);
        if (shown == null || !shown.id().equals(request.binaryId().toString())) throw new PeeringException(404, "No such binary");
        try (InputStream content = lending.binaryContent(request.binaryId()).orElseThrow(() -> new PeeringException(404, "No such binary"))) {
            return new Binary(shown.mimeType() == null ? "application/octet-stream" : shown.mimeType(), content.readAllBytes());
        } catch (IOException e) {
            throw new PeeringException(500, "Couldn't read the binary");
        }
    }

    private OutboundRelationshipRecord allowed(String relationshipId, long timestamp, String body, String signature) {
        OutboundRelationshipRecord relationship = authenticate(relationshipId, timestamp, body, signature)
                .orElseThrow(() -> new PeeringException(401, "Not signed for lookups over a relationship this domain knows"));
        if (!relationship.answersLookups()) {
            throw new PeeringException(403, "Lookups aren't answered over this relationship (it's " + relationship.status().name().toLowerCase() + ")");
        }
        return relationship;
    }

    private static Map<String, Object> lent(ProjectedItem item, Set<String> lent) {
        Map<String, Object> properties = new LinkedHashMap<>();
        item.properties().forEach((name, value) -> {
            if (lent.contains(name)) properties.put(name, value);
        });
        return properties;
    }

    /** Against the lookup key the target answered the request with: never the key this domain signs deliveries with. */
    private Optional<OutboundRelationshipRecord> authenticate(String relationshipId, long timestamp, String body, String signature) {
        UUID id;
        try {
            id = UUID.fromString(relationshipId);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        return store.outbound(id).filter(r -> r.targetPublicKey() != null && RequestSigning.verify(
                RequestSigning.decodePublicKey(r.targetPublicKey()), relationshipId, Instant.ofEpochMilli(timestamp), body, signature, Instant.now()));
    }
}
