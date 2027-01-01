/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.OutboundHandshake;
import org.ntrloc.graph.peering.exchange.PeeringClient;
import org.ntrloc.graph.peering.exchange.RequestSigning;
import org.ntrloc.graph.peering.exchange.outbound.PeeringLookups;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.peering.ProxyResolver;
import org.ntrloc.graph.configuration.peering.InboundRelationshipRecord;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.SortSpec;
import org.ntrloc.graph.inventory.item.projection.lang.DisplayBinary;
import org.springframework.lang.Nullable;

import tools.jackson.databind.ObjectMapper;

/**
 * Looks up and searches, as a relationship's target, what it may see at the source, for the starter's projections. Kept
 * short: a projection that can't be answered quickly shows its proxies as unavailable. Results are named in local
 * terms, with display binaries served through PeeringBinaryController.
 */
public class PeeringProxyResolver implements ProxyResolver {

    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    private final PeeringRelationshipService store;
    private final PeeringClient client;
    private final PeeringOrigins origins;
    private final SchemaService schemaService;
    private final ObjectMapper objectMapper;

    /**
     * Creates the resolver.
     *
     * @param store the relationships
     * @param client asks the sources
     * @param origins maps foreign things to local ones
     * @param schemaService names lent types and properties
     * @param objectMapper reads the answers
     */
    public PeeringProxyResolver(PeeringRelationshipService store, PeeringClient client, PeeringOrigins origins, SchemaService schemaService,
                         ObjectMapper objectMapper) {
        this.store = store;
        this.client = client;
        this.origins = origins;
        this.schemaService = schemaService;
        this.objectMapper = objectMapper;
    }

    @Override
    public Map<UUID, ResolvedItem> resolve(String source, Set<UUID> originItemIds, Set<String> links) {
        InboundRelationshipRecord relationship = lookable(source);
        Map<UUID, String> typeNames = new HashMap<>();
        List<UUID> ids = List.copyOf(originItemIds);
        Map<UUID, ResolvedItem> resolved = new HashMap<>();
        for (int from = 0; from < ids.size(); from += PeeringLookups.MAX_ITEMS) {
            List<UUID> chunk = new ArrayList<>(ids.subList(from, Math.min(ids.size(), from + PeeringLookups.MAX_ITEMS)));
            for (Delivery.LookedUp item : lookUp(relationship, chunk, List.copyOf(links)).items()) {
                resolved.put(item.id(), new ResolvedItem(new LinkedHashMap<>(item.properties()), item.displayLabel(),
                        followed(source, item, typeNames), local(source, item.id(), item.displayBinary())));
            }
        }
        return resolved;
    }

    @Override
    public Map<UUID, ReachedItem> reach(String source, Set<UUID> originItemIds, Set<String> links) {
        InboundRelationshipRecord relationship = lookable(source);
        Map<UUID, String> typeNames = new HashMap<>();
        Map<UUID, ReachedItem> reached = new HashMap<>();
        for (Delivery.LookedUp item : lookUp(relationship, List.copyOf(originItemIds), List.copyOf(links)).items()) {
            reached.put(item.id(), new ReachedItem(item.id(), typeNames.computeIfAbsent(item.originTypeId(), t -> localTypeName(source, t)),
                    new LinkedHashMap<>(item.properties()), item.displayLabel(), local(source, item.id(), item.displayBinary()),
                    followed(source, item, typeNames)));
        }
        return reached;
    }

    @Override
    public Found search(String source, UUID originTypeId, CollectionProjectionSpec spec, boolean displayBinary) {
        InboundRelationshipRecord relationship = lookable(source);
        // A peer sorts its items by one property, or a field every item has, at most.
        List<SortSpec> sort = spec.sort() == null ? List.of() : spec.sort();
        if (sort.size() > 1 || sort.stream().anyMatch(SortSpec.ByAggregate.class::isInstance)) {
            throw new IllegalArgumentException("A peer's items sort by one property or system field, at most");
        }
        String sortField = sort.stream().map(key -> key instanceof SortSpec.ByProperty p ? p.property() : ((SortSpec.BySystem) key).field()).findFirst()
                .orElse(null);
        String body = objectMapper.writeValueAsString(new Delivery.Search(originTypeId, spec.filter(), sortField,
                sort.isEmpty() ? null : sort.getFirst().direction(), spec.offset(), spec.limit(), spec.properties(), displayBinary));
        Delivery.SearchResult result = objectMapper.readValue(post(relationship, "/peering/v1/searches", body, "search"), Delivery.SearchResult.class);
        Map<UUID, String> typeNames = new HashMap<>();
        List<ReachedItem> items = result.items().stream().map(item -> new ReachedItem(item.id(),
                typeNames.computeIfAbsent(item.originTypeId(), t -> localTypeName(source, t)), new LinkedHashMap<>(item.properties()),
                item.displayLabel(), local(source, item.id(), item.displayBinary()))).toList();
        return new Found(items, result.totalCount());
    }

    /** The links followed from an item at the source, each to the item at its other end there. */
    private Map<String, List<ResolvedLink>> followed(String source, Delivery.LookedUp item, Map<UUID, String> typeNames) {
        Map<String, List<ResolvedLink>> followed = new LinkedHashMap<>();
        item.links().forEach((perspective, list) -> followed.put(perspective, list.stream().map(link -> new ResolvedLink(link.linkId(),
                new ReachedItem(link.id(), typeNames.computeIfAbsent(link.originTypeId(), t -> localTypeName(source, t)),
                        new LinkedHashMap<>(link.properties()), link.displayLabel(), local(source, link.id(), link.displayBinary())))).toList()));
        return followed;
    }

    private InboundRelationshipRecord lookable(String source) {
        InboundRelationshipRecord relationship = store.inbound(UUID.fromString(source))
                .orElseThrow(() -> new IllegalStateException("no relationship " + source));
        if (!relationship.mayLookUp()) {
            throw new IllegalStateException("'" + relationship.requesterName() + "' doesn't answer lookups over " + source
                    + (relationship.lookupsOffered() ? " (it's " + relationship.status().name().toLowerCase() + ")" : " (not offered)"));
        }
        return relationship;
    }

    private String localTypeName(String source, UUID originTypeId) {
        UUID local = origins.localTypeId(new ForeignOrigin(source, originTypeId))
                .orElseThrow(() -> new IllegalStateException("type " + originTypeId + " hasn't been lent over " + source));
        return schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(local)).findFirst().orElseThrow().name();
    }

    // A display binary's content is fetched through this domain, for the item (by its id at the source) that holds it.
    private static @Nullable DisplayBinary local(String source, UUID item, @Nullable DisplayBinary shown) {
        return shown == null ? null
                : new DisplayBinary(shown.id(), shown.mimeType(), PeeringBinaryController.PATH + "/" + source + "/" + item + "/" + shown.id());
    }

    private String reason(String body) {
        try {
            var message = objectMapper.readTree(body).get("message");
            if (message != null && message.isString()) return message.asString();
        } catch (RuntimeException ignored) {
            // not JSON: the body as it is
        }
        return OutboundHandshake.abbreviate(body);
    }

    private Delivery.LookupResult lookUp(InboundRelationshipRecord relationship, List<UUID> ids, List<String> links) {
        String body = objectMapper.writeValueAsString(new Delivery.Lookup(ids, links));
        return objectMapper.readValue(post(relationship, "/peering/v1/lookups", body, "lookup"), Delivery.LookupResult.class);
    }

    private String post(InboundRelationshipRecord relationship, String path, String body, String what) {
        PeeringClient.Response response;
        try {
            response = client.post(relationship.sourceUrl(), path, relationship.id().toString(),
                    RequestSigning.decodePrivateKey(store.targetPrivateKey(relationship)), RequestSigning.decodePublicKey(relationship.publicKey()), body, TIMEOUT);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted");
        } catch (Exception e) {
            throw new IllegalStateException("couldn't reach " + relationship.sourceUrl() + " (" + PeeringClient.describe(e) + ")", e);
        }
        if (response.status() == 400) {
            // Refused as asked (a search naming a property that isn't lent, say): the caller's to fix, so its reason goes back.
            throw new IllegalArgumentException(relationship.requesterName() + " refused the " + what + ": " + reason(response.body()));
        }
        if (!response.ok()) {
            throw new IllegalStateException(relationship.sourceUrl() + " refused the " + what + ": HTTP " + response.status() + " "
                    + OutboundHandshake.abbreviate(response.body()));
        }
        return response.body();
    }
}
