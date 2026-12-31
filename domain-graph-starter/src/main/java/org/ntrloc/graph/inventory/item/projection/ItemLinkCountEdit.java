/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.ItemEdit;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedConformance;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister.CardinalityStanding;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister.Standing;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisions;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisionStore.Revision;
import org.ntrloc.graph.inventory.item.projection.lang.ItemEdit.ToMeet;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedConformance.PerspectiveStanding;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The link-count axis of a single-item read's edit: per link name the reader may see, the limits at the item's own
 * cardinality revision and whether they may add one; for each name the item is behind on, its standing and one
 * LINK_COUNT group per newer revision.
 */
@Component
class ItemLinkCountEdit {

    record Result(Map<String, ItemEdit.Link> links, List<PerspectiveStanding> standings, List<ToMeet> toMeet) {}

    private final CardinalityRevisions cardinalityRevisions;
    private final RegisterStoreReader register;

    ItemLinkCountEdit(CardinalityRevisions cardinalityRevisions, RegisterStoreReader register) {
        this.cardinalityRevisions = cardinalityRevisions;
        this.register = register;
    }

    /** {@code creatable}: the link names the reader may add from the item. */
    Result read(AdminSchemaView schema, AdminItemDefinitionView type, UUID itemId, @Nullable Standing standing, UserGrantsView grants,
                List<String> creatable) {
        Map<String, ItemEdit.Link> links = new LinkedHashMap<>();
        List<PerspectiveStanding> standings = new ArrayList<>();
        List<ToMeet> toMeet = new ArrayList<>();
        if (type.links() == null) return new Result(links, standings, toMeet);
        Map<UUID, Integer> cardinality = cardinalityOf(standing);
        Map<UUID, CardinalityStanding> behind = behindOf(standing);
        Map<UUID, AdminItemLinkPerspectiveView> all = schema.allPerspectives();
        Map<UUID, List<Revision>> limitsOf = cardinalityRevisions.all(type.links().values().stream().flatMap(List::stream)
                .map(AdminItemLinkPerspectiveView::id).collect(Collectors.toSet()));
        type.links().forEach((name, ends) -> ends.forEach(p -> {
            if (links.containsKey(name) || !maySee(schema, all, p, grants)) return;
            int ownRevision = Math.max(1, cardinality.getOrDefault(p.id(), 0));
            List<Revision> limits = limitsOf.getOrDefault(p.id(), List.of()).stream().filter(r -> r.revision() >= ownRevision).toList();
            if (limits.isEmpty()) return;
            Revision ownLimits = cardinality.containsKey(p.id()) ? limits.getFirst() : limits.getLast();
            links.put(name, new ItemEdit.Link(ownLimits.revision(), ownLimits.min(), ownLimits.max(), creatable.contains(name)));
            CardinalityStanding perspectiveStanding = behind.get(p.id());
            if (perspectiveStanding != null) {
                standings.add(new PerspectiveStanding(name, perspectiveStanding.revision(), perspectiveStanding.latest()));
                toMeet.addAll(newer(name, limits, perspectiveStanding.revision(), register.countLinksForPerspective(itemId, p.id())));
            }
        }));
        return new Result(links, standings, toMeet);
    }

    // Which revision of each perspective's limits the item meets: none known without a standing.
    private static Map<UUID, Integer> cardinalityOf(@Nullable Standing standing) {
        return standing == null ? Map.of() : standing.cardinality();
    }

    // The perspectives whose limits the item is behind on.
    private static Map<UUID, CardinalityStanding> behindOf(@Nullable Standing standing) {
        return standing == null ? Map.of() : standing.cardinalityBehind();
    }

    private static List<ToMeet> newer(String name, List<Revision> limits, int own, int count) {
        return limits.stream().filter(r -> r.revision() > own)
                .map(r -> ToMeet.linkCount(name, r.revision(), new ProjectedConformance.Limits(r.min(), r.max()), unmet(r, count))).toList();
    }

    // Which of the revision's limits the count doesn't meet; null when it does.
    @Nullable
    private static ProjectedConformance.Limit unmet(Revision revision, int count) {
        if (revision.metBy(count)) return null;
        return !revision.minOnCreate() && count < revision.min() ? ProjectedConformance.Limit.MIN : ProjectedConformance.Limit.MAX;
    }

    /** A perspective is seen by a reader who may read an item type at its far end (as its links are). */
    private static boolean maySee(AdminSchemaView schema, Map<UUID, AdminItemLinkPerspectiveView> all, AdminItemLinkPerspectiveView p,
                                  UserGrantsView grants) {
        if (grants.isAdmin()) return true;
        UUID far = p.symmetric() ? p.id() : all.values().stream().filter(o -> o.linkId().equals(p.linkId()) && !o.id().equals(p.id()))
                .map(AdminItemLinkPerspectiveView::id).findFirst().orElse(null);
        return far != null && CardinalityRevisions.itemTypesWith(schema, far).stream().anyMatch(grants::mayReadItemType);
    }
}
