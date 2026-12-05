package org.ntrloc.graph.db;

import org.ntrloc.graph.db.partition.authorization.repository.UserGrantsView;
import org.ntrloc.graph.db.partition.register.ConformanceRegister;
import org.ntrloc.graph.db.partition.register.ConformanceRegister.CardinalityStanding;
import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.ntrloc.graph.db.partition.schema.CardinalityRevisions;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.StructuralDefinitions.Problem;
import org.ntrloc.graph.db.partition.schema.StructuralRevisions;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;
import org.ntrloc.graph.db.partition.schema.repository.CardinalityRevisionStore.Revision;
import org.ntrloc.graph.projection.ProjectedConformance;
import org.ntrloc.graph.projection.ProjectedConformance.PerspectiveStanding;
import org.ntrloc.graph.projection.ProjectedItem;
import org.ntrloc.graph.projection.ProjectedLink;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Where an item stands against its type's revisions, for a single-item projection (docs/ntrloc-schema-evolution-plan.md
 * steps 2.5, 4.6): its structural revision, each perspective on which its link count is behind (decision 23), and each
 * of its projected links that's behind its link type's latest (decision 22). One read for the item when it's at the
 * latest everywhere; the links' standings come with the links themselves (ProjectedLink.behind), and gaps are judged
 * only for what's behind. Everything named is what `grants`
 * may see: properties it may read on an item with these categories, link properties it may read from it, and
 * perspectives onto item types it may read.
 */
@Component
class ItemConformanceReader {

    private final ConformanceRegister conformance;
    private final RegisterStoreReader register;
    private final StructuralRevisions revisions;
    private final CardinalityRevisions cardinalityRevisions;
    private final SchemaService schemaService;

    ItemConformanceReader(ConformanceRegister conformance, RegisterStoreReader register,
                          StructuralRevisions revisions, CardinalityRevisions cardinalityRevisions, SchemaService schemaService) {
        this.conformance = conformance;
        this.register = register;
        this.revisions = revisions;
        this.cardinalityRevisions = cardinalityRevisions;
        this.schemaService = schemaService;
    }

    /** The item with its own conformance and its links' set, as far as this reader may see them. */
    ProjectedItem annotate(ProjectedItem item, UserGrantsView grants, Supplier<Set<UUID>> categoryIds) {
        ProjectedItem withLinks = item.links().isEmpty() ? item : item.withLinks(annotateLinks(item.links(), grants, categoryIds));
        return read(item.itemId(), grants, categoryIds).map(withLinks::withConformance).orElse(withLinks);
    }

    Optional<ProjectedConformance> read(UUID itemId, UserGrantsView grants, Supplier<Set<UUID>> categoryIds) {
        return conformance.standing(itemId).map(standing -> {
            List<PerspectiveStanding> perspectives = standing.cardinalityBehind().isEmpty() ? List.of()
                    : perspectivesBehind(itemId, standing.itemTypeId(), standing.cardinalityBehind(), grants);
            if (standing.revision() >= standing.latest()) {
                return new ProjectedConformance(standing.revision(), standing.latest(), List.of(), perspectives);
            }
            Map<UUID, Object> values = register.committedValues(standing.itemTypeId(), List.of(itemId)).getOrDefault(itemId, Map.of());
            List<Problem> gaps = revisions.gapsToLatest(standing.itemTypeId(), values);
            Set<UUID> readable = grants.isAdmin() ? null : readable(grants.propertyReadGrantsByCategory(), categoryIds.get());
            return new ProjectedConformance(standing.revision(), standing.latest(), named(gaps, standing.itemTypeId(), readable), perspectives);
        });
    }

    private List<PerspectiveStanding> perspectivesBehind(UUID itemId, UUID itemTypeId, Map<UUID, CardinalityStanding> behind,
                                                         UserGrantsView grants) {
        AdminSchemaView schema = schemaService.getAdminSchema();
        AdminItemDefinitionView type = schema.items().stream().filter(t -> t.id().equals(itemTypeId)).findFirst().orElse(null);
        if (type == null || type.links() == null) return List.of();
        Map<UUID, AdminItemLinkPerspectiveView> all = schema.allPerspectives();
        List<PerspectiveStanding> standings = new ArrayList<>();
        type.links().forEach((name, list) -> list.forEach(p -> {
            CardinalityStanding standing = behind.get(p.id());
            if (standing == null || !maySee(schema, all, p, grants)) return;
            int count = register.countLinksForPerspective(itemId, p.id());
            String message = cardinalityRevisions.latest(p.id()).map(latest -> shortOf(latest, count)).orElse(null);
            standings.add(new PerspectiveStanding(name, standing.revision(), standing.latest(), message));
        }));
        return standings;
    }

    // What the latest asks that the count doesn't give; null when it does (the item moves up shortly).
    @Nullable
    private static String shortOf(Revision latest, int count) {
        if (latest.metBy(count)) return null;
        if (!latest.minOnCreate() && count < latest.min()) return "the latest needs at least " + latest.min() + " " + links(latest.min());
        return "the latest allows at most " + latest.max() + " " + links(latest.max());
    }

    private static String links(int n) {
        return n == 1 ? "link" : "links";
    }

    // A perspective is seen by a reader who may read an item type at its far end (as its links are).
    private static boolean maySee(AdminSchemaView schema, Map<UUID, AdminItemLinkPerspectiveView> all, AdminItemLinkPerspectiveView p,
                                  UserGrantsView grants) {
        if (grants.isAdmin()) return true;
        UUID far = p.symmetric() ? p.id() : all.values().stream().filter(o -> o.linkId().equals(p.linkId()) && !o.id().equals(p.id()))
                .map(AdminItemLinkPerspectiveView::id).findFirst().orElse(null);
        return far != null && CardinalityRevisions.itemTypesWith(schema, far).stream().anyMatch(grants::mayReadItemType);
    }

    // Each link behind came with its standing and values (ProjectedLink.behind, read with the link); its gaps are judged
    // from those, naming only link properties the reader may read from this item.
    private Map<String, List<ProjectedLink>> annotateLinks(Map<String, List<ProjectedLink>> links, UserGrantsView grants,
                                                           Supplier<Set<UUID>> categoryIds) {
        if (links.values().stream().flatMap(List::stream).noneMatch(l -> l.behind() != null)) return links;
        Set<UUID> readable = grants.isAdmin() ? null : readable(grants.linkPropertyReadGrantsByCategory(), categoryIds.get());
        Map<String, List<ProjectedLink>> annotated = new LinkedHashMap<>();
        links.forEach((name, list) -> annotated.put(name, list.stream().map(link -> {
            ProjectedLink.Behind behind = link.behind();
            if (behind == null) return link;
            List<Problem> gaps = revisions.gapsToLatest(behind.linkTypeId(), behind.values());
            return link.withConformance(new ProjectedConformance(behind.revision(), behind.latest(), named(gaps, behind.linkTypeId(), readable)));
        }).toList()));
        return annotated;
    }

    private List<ProjectedConformance.Gap> named(List<Problem> gaps, UUID ownerId, @Nullable Set<UUID> readable) {
        Map<UUID, String> names = revisions.currentPropertyNames(ownerId);
        return gaps.stream().filter(g -> readable == null || readable.contains(g.propertyId()))
                .map(g -> new ProjectedConformance.Gap(names.getOrDefault(g.propertyId(), ""), g.message())).toList();
    }

    private static Set<UUID> readable(Map<UUID, Set<UUID>> grantsByCategory, Set<UUID> categoryIds) {
        Map<UUID, Set<UUID>> byCategory = new HashMap<>(grantsByCategory);
        byCategory.keySet().retainAll(categoryIds);
        return byCategory.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
    }
}
