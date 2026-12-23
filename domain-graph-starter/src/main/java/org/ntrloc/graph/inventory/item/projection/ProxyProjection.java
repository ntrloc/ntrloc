/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedLink;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedProxy;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectionResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.springframework.lang.Nullable;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.LentKind;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.peering.ProxyResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Component;

// Resolving proxies on demand (domain peering design summary §7): after a projection is assembled, every proxy in it
// -- at the top or reached through links, however deep -- is marked as one, and its data looked up at its source
// through the installed ProxyResolver, one call per source (and set of links to follow) per projection, never one per
// item. What the source says replaces the proxy's (empty) values and its display label; a source that can't answer
// leaves its proxies as they are, marked UNAVAILABLE, rather than failing the read: a projection resolves as far as
// it can.
//
// Lent links (§11.12): a link the projection asks for on a proxy, leading to a lent type, is of a lent link type, whose
// links are never held here -- they're the source's. Such links are sent along with the lookup and what comes back is
// spliced in, put in local terms: an item of a placeholder type this domain holds a proxy for comes back as that proxy
// (so its own links here still work), anything else marked REACHED (its id is the source's). One hop: links asked for
// beyond what comes back aren't followed.
//
// Copies (§11.12, a materialized type's items) are held here with their values: they're read as they are, marked HELD,
// and never looked up. Their links to other items held here are held here too (materialized-proxies-design §9.9) and
// read as local links are; links to what isn't held aren't followed yet.
//
// An item not held here (of a referenced type, or of a placeholder type the source never sent) is read on its own at
// its source (reach), with the links asked for on it. A collection projection over a referenced or placeholder type is
// run at its source (search): its values are there, not here.
//
// Interim: only an admin's projections look proxies up. Whose grants govern a foreign item's properties (§9) isn't
// settled, so nobody else sees more than the empty proxy yet (marked NOT_RESOLVED), and nobody else's search of a lent
// type finds anything.
//
// Same place as ProjectedUserInfoEnricher, for the same reason: it crosses partitions (projection, schema, peering).
@Component
public class ProxyProjection {

    private static final Logger LOG = LoggerFactory.getLogger(ProxyProjection.class);

    private final PeeringOrigins origins;
    private final SchemaService schemaService;
    private final ObjectProvider<ProxyResolver> resolver;

    public ProxyProjection(PeeringOrigins origins, SchemaService schemaService, ObjectProvider<ProxyResolver> resolver) {
        this.origins = origins;
        this.schemaService = schemaService;
        this.resolver = resolver;
    }

    /**
     * links: what the projection asked to follow from the item, as its spec has it (null: nothing). displayBinary: whether
     * the projection asked for display binaries (ProjectionSpec.includeDisplayBinary), here the ones sources send.
     */
    public Optional<ProjectedItem> resolve(Optional<ProjectedItem> item, UserGrantsView grants, @Nullable Map<String, LinkProjectionSpec> links,
                                           boolean displayBinary) {
        return item.map(found -> lookUp(List.of(found), grants, links, displayBinary).rewrite(found, links));
    }

    /**
     * An item of a reached-only type, read on its own: never held here, so asked of its source (§11.10). Empty if the type
     * isn't reached-only, or the source says it can't be reached; marked UNAVAILABLE (values empty) if the source can't be
     * asked, or NOT_RESOLVED if nothing here may ask. No links: what links to it is the source's.
     */
    public Optional<ProjectedItem> reach(UUID itemTypeId, String itemTypeName, UUID itemId, UserGrantsView grants, boolean displayBinary,
                                         @Nullable Map<String, LinkProjectionSpec> links) {
        Optional<ForeignOrigin> typeOrigin = origins.typeOrigin(itemTypeId);
        if (typeOrigin.isEmpty()) return Optional.empty();
        String source = typeOrigin.get().source();
        ProxyResolver installed = resolver.getIfAvailable();
        if (installed == null || !grants.isAdmin()) return Optional.of(reachedItem(itemId, itemTypeName, Map.of(), itemId.toString(), ProjectedProxy.NOT_RESOLVED));
        try {
            ProxyResolver.ReachedItem found = installed.reach(source, Set.of(itemId), links == null ? Set.of() : links.keySet()).get(itemId);
            return Optional.ofNullable(found).map(f -> inLocalTerms(source, f, displayBinary, typesByName()));
        } catch (RuntimeException e) {
            LOG.warn("Couldn't reach item {} at source '{}': {}", itemId, source, e.getMessage());
        }
        return Optional.of(reachedItem(itemId, itemTypeName, Map.of(), itemId.toString(), ProjectedProxy.UNAVAILABLE));
    }

    private static ProjectedItem reachedItem(UUID id, String type, Map<String, Object> properties, String label, ProjectedProxy proxy) {
        return new ProjectedItem(id, type, properties, Map.of(), null, null, label, null, null, null, null, null, null, null, null, null, proxy, null, null);
    }

    /**
     * A collection projection over a type lent to this domain (referenced or placeholder), run at its source (§11.12).
     * Its items come back in local terms (a proxy held here, or REACHED), one page of them, with no links. Properties the
     * spec didn't ask for (a display binary's, which comes along when one is asked for) are left out. A source that can't
     * be asked, or a caller who may not look proxies up, finds nothing; a search the source refuses as asked is a 400.
     */
    public ProjectionResult search(UUID itemTypeId, CollectionProjectionSpec spec, UserGrantsView grants, boolean displayBinary) {
        ForeignOrigin typeOrigin = origins.typeOrigin(itemTypeId).orElseThrow(() -> new IllegalArgumentException(itemTypeId + " isn't lent"));
        ProxyResolver installed = resolver.getIfAvailable();
        ProjectionResult none = new ProjectionResult(List.of(), 0, 0, null, null);
        if (installed == null || !grants.isAdmin()) return none;
        try {
            ProxyResolver.Found found = installed.search(typeOrigin.source(), typeOrigin.id(), spec, displayBinary);
            Map<String, UUID> types = typesByName();
            List<ProjectedItem> items = found.items().stream()
                    .map(item -> asked(inLocalTerms(typeOrigin.source(), item, displayBinary, types), spec.properties())).toList();
            return new ProjectionResult(items, found.totalCount(), found.totalCount(), null, null);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (RuntimeException e) {
            LOG.warn("Couldn't search {} at source '{}': {}", spec.itemTypeName(), typeOrigin.source(), e.getMessage());
            return none;
        }
    }

    // Only the properties a projection asked for -- every one, when it named none -- by their top-level names.
    private static ProjectedItem asked(ProjectedItem item, @Nullable List<String> requested) {
        if (requested == null) return item;
        Map<String, Object> properties = new LinkedHashMap<>();
        item.properties().forEach((name, value) -> {
            if (requested.stream().anyMatch(r -> r.equals(name) || r.startsWith(name + "."))) properties.put(name, value);
        });
        return item.withProperties(properties);
    }

    /**
     * An item as its source has it, in local terms: if its type is a placeholder type and a proxy for it is held here,
     * that proxy (by its id here, RESOLVED, with the source's values); otherwise REACHED, by the source's id. Its links
     * (reach only) are put in local terms the same way.
     */
    ProjectedItem inLocalTerms(String source, ProxyResolver.ReachedItem found, boolean displayBinary, Map<String, UUID> types) {
        UUID localType = types.get(found.itemType());
        Optional<UUID> proxy = localType != null && origins.kind(localType).filter(k -> k != LentKind.REFERENCED).isPresent()
                ? origins.localItemId(new ForeignOrigin(source, found.id())) : Optional.empty();
        Map<String, List<ProjectedLink>> links = new LinkedHashMap<>();
        found.links().forEach((perspective, list) -> links.put(perspective, list.stream()
                .map(link -> new ProjectedLink(link.linkId(), Map.of(), inLocalTerms(source, link.item(), displayBinary, types), null, null, null, null, null, null, null))
                .toList()));
        ProjectedItem item = reachedItem(proxy.orElse(found.id()), found.itemType(), found.properties(), found.displayLabel(),
                proxy.isPresent() ? ProjectedProxy.RESOLVED : ProjectedProxy.REACHED);
        return item.withDisplayBinary(displayBinary ? found.displayBinary() : null, links);
    }

    Map<String, UUID> typesByName() {
        Map<String, UUID> types = new HashMap<>();
        schemaService.getAdminSchema().items().forEach(t -> types.put(t.name(), t.id()));
        return types;
    }

    public ProjectionResult resolve(ProjectionResult result, UserGrantsView grants, @Nullable Map<String, LinkProjectionSpec> links,
                                    boolean displayBinary) {
        Lookup lookup = lookUp(result.items(), grants, links, displayBinary);
        if (lookup.isEmpty()) return result;
        return new ProjectionResult(result.items().stream().map(item -> lookup.rewrite(item, links)).toList(),
                result.totalCount(), result.facetedCount(), result.facets(), result.stateMachineFacets());
    }

    private Lookup lookUp(List<ProjectedItem> items, UserGrantsView grants, @Nullable Map<String, LinkProjectionSpec> links, boolean displayBinary) {
        Map<UUID, Set<String>> asked = new HashMap<>(); // every item in the tree -> the links asked for on it
        items.forEach(item -> collect(item, links, asked));
        Map<UUID, ForeignOrigin> proxies = new HashMap<>(origins.itemOrigins(asked.keySet()));
        if (proxies.isEmpty()) return new Lookup(Map.of(), Set.of(), Map.of(), Set.of(), Map.of(), displayBinary, this, Map.of());
        Map<UUID, String> typeOf = new HashMap<>();
        items.forEach(item -> typesOf(item, typeOf));
        // Copies are read as they're held: not looked up.
        Map<String, UUID> types = typesByName();
        Set<UUID> held = new HashSet<>();
        proxies.keySet().forEach(id -> {
            UUID type = types.get(typeOf.get(id));
            if (type != null && origins.isMaterialized(type)) held.add(id);
        });
        proxies.keySet().removeAll(held);

        // Of the links asked for on each proxy, those leading to a lent type: of a lent link type, followed at the source.
        Map<String, Boolean> lent = new HashMap<>();
        Map<UUID, Set<String>> forwarded = new HashMap<>();
        proxies.keySet().forEach(id -> forwarded.put(id, new TreeSet<>(asked.get(id).stream()
                .filter(p -> leadsToLentType(typeOf.get(id), p, lent)).toList())));

        Map<UUID, ProxyResolver.ResolvedItem> resolved = new HashMap<>();
        Set<UUID> tried = new HashSet<>();
        ProxyResolver installed = resolver.getIfAvailable();
        if (installed != null && grants.isAdmin()) {
            record Ask(String source, Set<String> links) {}
            Map<Ask, List<UUID>> byAsk = new LinkedHashMap<>();
            proxies.forEach((id, origin) -> byAsk.computeIfAbsent(new Ask(origin.source(), forwarded.get(id)), _ -> new ArrayList<>()).add(id));
            byAsk.forEach((ask, ids) -> {
                tried.addAll(ids);
                Set<UUID> originIds = new HashSet<>();
                ids.forEach(id -> originIds.add(proxies.get(id).id()));
                try {
                    Map<UUID, ProxyResolver.ResolvedItem> answer = installed.resolve(ask.source(), originIds, ask.links());
                    ids.forEach(id -> {
                        ProxyResolver.ResolvedItem found = answer.get(proxies.get(id).id());
                        if (found != null) resolved.put(id, found);
                    });
                } catch (RuntimeException e) {
                    LOG.warn("Couldn't look up {} proxied item(s) from source '{}': {}", originIds.size(), ask.source(), e.getMessage());
                }
            });
        }
        return new Lookup(proxies, held, resolved, tried, forwarded, displayBinary, this, types);
    }

    private static void collect(ProjectedItem item, @Nullable Map<String, LinkProjectionSpec> links, Map<UUID, Set<String>> acc) {
        acc.computeIfAbsent(item.itemId(), _ -> new HashSet<>()).addAll(links == null ? Set.of() : links.keySet());
        item.links().forEach((perspective, list) -> list.forEach(link -> collect(link.item(), childSpec(links, perspective), acc)));
    }

    private static void typesOf(ProjectedItem item, Map<UUID, String> acc) {
        acc.put(item.itemId(), item.itemType());
        item.links().values().forEach(list -> list.forEach(link -> typesOf(link.item(), acc)));
    }

    private static @Nullable Map<String, LinkProjectionSpec> childSpec(@Nullable Map<String, LinkProjectionSpec> links, String perspective) {
        LinkProjectionSpec child = links == null ? null : links.get(perspective);
        return child == null ? null : child.links();
    }

    private boolean leadsToLentType(@Nullable String typeName, String perspective, Map<String, Boolean> cache) {
        if (typeName == null) return false;
        return cache.computeIfAbsent(typeName + "\n" + perspective, _ -> {
            var schema = schemaService.getAdminSchema();
            var type = schema.items().stream().filter(t -> t.name().equals(typeName)).findFirst();
            if (type.isEmpty() || type.get().links() == null || !type.get().links().containsKey(perspective)) return false;
            return type.get().links().get(perspective).stream().flatMap(p -> p.targets().stream())
                    .map(target -> schema.items().stream().filter(t -> t.name().equals(target.name())).findFirst())
                    .anyMatch(target -> target.isPresent() && origins.isForeignType(target.get().id()));
        });
    }

    private record Lookup(Map<UUID, ForeignOrigin> proxies, Set<UUID> held, Map<UUID, ProxyResolver.ResolvedItem> resolved, Set<UUID> tried,
                          Map<UUID, Set<String>> forwarded, boolean displayBinary, ProxyProjection projection, Map<String, UUID> types) {

        boolean isEmpty() {
            return proxies.isEmpty() && held.isEmpty();
        }

        ProjectedItem rewrite(ProjectedItem item, @Nullable Map<String, LinkProjectionSpec> spec) {
            if (isEmpty()) return item;
            Map<String, List<ProjectedLink>> links = new LinkedHashMap<>();
            item.links().forEach((name, list) -> links.put(name,
                    list.stream().map(link -> link.withItem(rewrite(link.item(), childSpec(spec, name)))).toList()));
            if (held.contains(item.itemId())) return item.asProxy(item.properties(), item.displayLabel(), links, ProjectedProxy.HELD);
            if (!proxies.containsKey(item.itemId())) return item.withLinks(links);

            ProxyResolver.ResolvedItem found = resolved.get(item.itemId());
            if (found != null) {
                Map<String, Object> properties = new LinkedHashMap<>(item.properties());
                properties.putAll(found.properties());
                for (String perspective : forwarded.getOrDefault(item.itemId(), Set.of())) {
                    String source = proxies.get(item.itemId()).source();
                    links.put(perspective, found.links().getOrDefault(perspective, List.of()).stream().map(link -> followed(source, link)).toList());
                }
                ProjectedItem proxy = item.asProxy(properties, found.displayLabel(), links, ProjectedProxy.RESOLVED);
                return displayBinary ? proxy.withDisplayBinary(found.displayBinary(), links) : proxy;
            }
            return item.asProxy(item.properties(), item.displayLabel(), links,
                    tried.contains(item.itemId()) ? ProjectedProxy.UNAVAILABLE : ProjectedProxy.NOT_RESOLVED);
        }

        // The link isn't held here (nor, unless it's a proxy, its item), so there's nothing local to say of it: no audit, no
        // permissions.
        private ProjectedLink followed(String source, ProxyResolver.ResolvedLink link) {
            ProjectedItem item = projection.inLocalTerms(source, link.item(), displayBinary, types);
            return new ProjectedLink(link.linkId(), Map.of(), item, null, null, null, null, null, null, null);
        }
    }
}
