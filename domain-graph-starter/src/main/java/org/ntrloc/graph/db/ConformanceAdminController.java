package org.ntrloc.graph.db;

import org.ntrloc.graph.db.partition.register.ConformanceRegister;
import org.ntrloc.graph.db.partition.register.InUseRegister;
import org.ntrloc.graph.db.partition.register.LinkConformanceRegister;
import org.ntrloc.graph.db.partition.schema.CardinalityRevisions;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.StructuralRevisions;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;
import org.ntrloc.graph.db.partition.schema.repository.CardinalityRevisionStore.Revision;
import org.ntrloc.graph.db.partition.schema.repository.StructuralRevisionStore.Latest;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.IntStream;

// An item type's revisions and how many items are at each (docs/ntrloc-schema-evolution-plan.md steps 2.5, 4.6), for
// the Schema screen; admins only: its structure's; for each of its perspectives, the link-count revisions and how many
// of its items are at each (not judged yet: a perspective it gained after they were made); and for each link type it
// has a perspective onto, the link type's revisions and how many links are at each. Counts come from the conformance
// registers, as of now.
@RestController
public class ConformanceAdminController {

    public record RevisionCount(int revision, long items) {}

    public record CardinalityRevisionCount(int revision, int min, @Nullable Integer max, boolean minOnCreate, boolean maxGoingForward,
                                           long items) {}

    public record PerspectiveRevisions(UUID perspectiveId, String perspective, int latest, long itemsBehind, long itemsNotJudged,
                                       List<CardinalityRevisionCount> revisions) {}

    /** perspective: this item type's name for the link type. */
    public record LinkTypeRevisions(UUID linkTypeId, String perspective, int latest, long linksBehind, List<RevisionCount> revisions,
                                    List<Integer> inUse, List<String> deprecatedHeld) {}

    /** inUse: revisions some item or link is at, and the latest (step 5.3); deprecatedHeld: deprecated properties still held, by name. */
    public record TypeRevisions(int latest, long itemsBehind, List<RevisionCount> revisions, List<PerspectiveRevisions> perspectives,
                                List<LinkTypeRevisions> linkTypes, List<Integer> inUse, List<String> deprecatedHeld) {}

    private final StructuralRevisions revisions;
    private final CardinalityRevisions cardinalityRevisions;
    private final ConformanceRegister conformance;
    private final LinkConformanceRegister linkConformance;
    private final SchemaService schemaService;
    private final ExternalPrincipalResolver principalResolver;
    private final InUse inUse;

    public ConformanceAdminController(StructuralRevisions revisions, CardinalityRevisions cardinalityRevisions, ConformanceRegister conformance,
                                      LinkConformanceRegister linkConformance, SchemaService schemaService,
                                      ExternalPrincipalResolver principalResolver, InUse inUse) {
        this.revisions = revisions;
        this.cardinalityRevisions = cardinalityRevisions;
        this.conformance = conformance;
        this.linkConformance = linkConformance;
        this.schemaService = schemaService;
        this.principalResolver = principalResolver;
        this.inUse = inUse;
    }

    @GetMapping("/api/admin/schema/item-types/{itemTypeId}/revisions")
    TypeRevisions revisions(@PathVariable UUID itemTypeId, Authentication authentication) {
        if (!principalResolver.resolve(authentication).isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can see an item type's revisions");
        }
        int latest = revisions.latest(itemTypeId).map(Latest::revision)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such item type"));
        List<RevisionCount> all = newestFirst(latest, conformance.countsByRevision(itemTypeId));
        AdminItemDefinitionView type = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(itemTypeId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such item type"));
        List<PerspectiveRevisions> perspectives = new ArrayList<>();
        List<LinkTypeRevisions> linkTypes = new ArrayList<>();
        if (type.links() != null) {
            new TreeMap<>(type.links()).forEach((name, list) -> list.forEach(p -> {
                perspectives.add(perspectiveRevisions(itemTypeId, name, p.id()));
                revisions.latest(p.linkId()).ifPresent(l -> {
                    List<RevisionCount> links = newestFirst(l.revision(), linkConformance.countsByRevision(p.linkId()));
                    InUseRegister.InUse used = inUse(p.linkId(), l.revision());
                    linkTypes.add(new LinkTypeRevisions(p.linkId(), name, l.revision(), behind(l.revision(), links), links, used.revisions(),
                            names(used, AdminSchemaView.properties(schemaService.getAdminSchema().links().stream()
                                    .filter(t -> t.id().equals(p.linkId())).findFirst().orElseThrow()))));
                });
            }));
        }
        InUseRegister.InUse used = inUse(itemTypeId, latest);
        return new TypeRevisions(latest, behind(latest, all), all, perspectives, linkTypes, used.revisions(), names(used, AdminSchemaView.properties(type)));
    }

    // Not worked out yet (a type just made): only its latest.
    private InUseRegister.InUse inUse(UUID ownerId, int latest) {
        return inUse.of(ownerId).orElseGet(() -> new InUseRegister.InUse(List.of(latest), Map.of(), Set.of()));
    }

    private static List<String> names(InUseRegister.InUse used, Map<UUID, AdminPropertyDefinitionView> properties) {
        return used.deprecatedHeld().stream().map(properties::get).filter(java.util.Objects::nonNull).map(AdminPropertyDefinitionView::name).sorted().toList();
    }

    private PerspectiveRevisions perspectiveRevisions(UUID itemTypeId, String name, UUID perspectiveId) {
        Map<Integer, Long> counts = conformance.countsByCardinalityRevision(itemTypeId, perspectiveId);
        List<Revision> all = cardinalityRevisions.from(perspectiveId, 1);
        int latest = all.isEmpty() ? 0 : all.getLast().revision();
        List<CardinalityRevisionCount> rows = all.reversed().stream().map(r -> new CardinalityRevisionCount(r.revision(), r.min(), r.max(),
                r.minOnCreate(), r.maxGoingForward(), counts.getOrDefault(r.revision(), 0L))).toList();
        long behind = rows.stream().filter(r -> r.revision() < latest).mapToLong(CardinalityRevisionCount::items).sum();
        return new PerspectiveRevisions(perspectiveId, name, latest, behind, counts.getOrDefault(0, 0L), rows);
    }

    private static List<RevisionCount> newestFirst(int latest, Map<Integer, Long> counts) {
        return IntStream.rangeClosed(1, latest).map(r -> latest + 1 - r).mapToObj(r -> new RevisionCount(r, counts.getOrDefault(r, 0L))).toList();
    }

    private static long behind(int latest, List<RevisionCount> counts) {
        return counts.stream().filter(c -> c.revision() < latest).mapToLong(RevisionCount::items).sum();
    }
}
