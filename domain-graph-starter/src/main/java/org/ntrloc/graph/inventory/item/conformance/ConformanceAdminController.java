/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisions;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisions;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisionStore.Revision;
import org.ntrloc.graph.configuration.schema.revision.StructuralRevisionStore.Latest;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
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

/**
 * An item type's revisions and how many items are at each, for the Schema screen; admins only: its structure's; for
 * each of its perspectives, the link-count revisions and how many of its items are at each (not judged yet: a
 * perspective it gained after they were made); and for each link type it has a perspective onto, the link type's
 * revisions and how many links are at each. Counts come from the conformance registers, as of now.
 */
@RestController
public class ConformanceAdminController {

    /**
     * A revision, and how many items or links are at it.
     *
     * @param revision the revision
     * @param items how many
     */
    public record RevisionCount(int revision, long items) {}

    /**
     * A cardinality revision, and how many items are at it.
     *
     * @param revision the revision
     * @param min its minimum
     * @param max its maximum; null for any number
     * @param minOnCreate whether the minimum holds only on create
     * @param maxGoingForward whether the maximum holds only going forward
     * @param items how many items are at it
     */
    public record CardinalityRevisionCount(int revision, int min, @Nullable Integer max, boolean minOnCreate, boolean maxGoingForward,
                                           long items) {}

    /**
     * A perspective's cardinality revisions.
     *
     * @param perspectiveId the perspective
     * @param perspective its name
     * @param latest the latest revision
     * @param itemsBehind how many items are behind it
     * @param itemsNotJudged how many items aren't judged on it yet
     * @param revisions the revisions
     */
    public record PerspectiveRevisions(UUID perspectiveId, String perspective, int latest, long itemsBehind, long itemsNotJudged,
                                       List<CardinalityRevisionCount> revisions) {}

    /**
     * perspective: this item type's name for the link type.
     *
     * @param linkTypeId the link type
     * @param perspective this item type's name for it
     * @param latest the latest revision
     * @param linksBehind how many links are behind it
     * @param revisions the revisions
     * @param inUse revisions some link is at, and the latest
     * @param deprecatedHeld deprecated properties still held, by name
     */
    public record LinkTypeRevisions(UUID linkTypeId, String perspective, int latest, long linksBehind, List<RevisionCount> revisions,
                                    List<Integer> inUse, List<String> deprecatedHeld) {}

    /**
     * An item type's revisions.
     *
     * @param latest the latest revision
     * @param itemsBehind how many items are behind it
     * @param revisions the revisions
     * @param perspectives its perspectives' cardinality revisions
     * @param linkTypes the link types it has a perspective onto
     * @param inUse revisions some item is at, and the latest
     * @param deprecatedHeld deprecated properties still held, by name
     */
    public record TypeRevisions(int latest, long itemsBehind, List<RevisionCount> revisions, List<PerspectiveRevisions> perspectives,
                                List<LinkTypeRevisions> linkTypes, List<Integer> inUse, List<String> deprecatedHeld) {}

    private final StructuralRevisions revisions;
    private final CardinalityRevisions cardinalityRevisions;
    private final ConformanceRegister conformance;
    private final LinkConformanceRegister linkConformance;
    private final SchemaService schemaService;
    private final ExternalPrincipalResolver principalResolver;
    private final RevisionsInUseService revisionsInUse;
    private final PropertiesInUseService propertiesInUse;

    /**
     * Creates the controller.
     *
     * @param revisions structural revisions
     * @param cardinalityRevisions cardinality revisions
     * @param conformance the items' conformance
     * @param linkConformance the links' conformance
     * @param schemaService reads the schema
     * @param principalResolver who is asking
     * @param revisionsInUse the revisions in use
     * @param propertiesInUse the properties in use
     */
    public ConformanceAdminController(StructuralRevisions revisions, CardinalityRevisions cardinalityRevisions, ConformanceRegister conformance,
                                      LinkConformanceRegister linkConformance, SchemaService schemaService,
                                      ExternalPrincipalResolver principalResolver, RevisionsInUseService revisionsInUse,
                                      PropertiesInUseService propertiesInUse) {
        this.revisions = revisions;
        this.cardinalityRevisions = cardinalityRevisions;
        this.conformance = conformance;
        this.linkConformance = linkConformance;
        this.schemaService = schemaService;
        this.principalResolver = principalResolver;
        this.revisionsInUse = revisionsInUse;
        this.propertiesInUse = propertiesInUse;
    }

    @GetMapping("/api/admin/schema/item-types/{itemTypeId}/revisions")
    TypeRevisions revisions(@PathVariable UUID itemTypeId, Authentication authentication) {
        if (!principalResolver.resolve(authentication).isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can see an item type's revisions");
        }
        int latest = revisions.latest(itemTypeId).map(Latest::revision)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such item type"));
        List<RevisionCount> all = newestFirst(latest, conformance.countsByRevision(itemTypeId));
        AdminItemDefinitionView type = schemaService.getAdminSchema().getItem(itemTypeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such item type"));
        List<PerspectiveRevisions> perspectives = new ArrayList<>();
        List<LinkTypeRevisions> linkTypes = new ArrayList<>();
        if (type.links() != null) {
            new TreeMap<>(type.links()).forEach((name, list) -> list.forEach(p -> {
                perspectives.add(perspectiveRevisions(itemTypeId, name, p.id()));
                revisions.latest(p.linkId()).ifPresent(l -> {
                    List<RevisionCount> links = newestFirst(l.revision(), linkConformance.countsByRevision(p.linkId()));
                    linkTypes.add(new LinkTypeRevisions(p.linkId(), name, l.revision(), behind(l.revision(), links), links,
                            revisionsInUse(p.linkId(), l.revision()), deprecatedHeld(p.linkId(), AdminSchemaView.properties(schemaService.getAdminSchema().getLink(p.linkId()).orElseThrow()))));
                });
            }));
        }
        return new TypeRevisions(latest, behind(latest, all), all, perspectives, linkTypes, revisionsInUse(itemTypeId, latest),
                deprecatedHeld(itemTypeId, AdminSchemaView.properties(type)));
    }

    /** Not worked out yet (a type just made): only its latest. */
    private List<Integer> revisionsInUse(UUID ownerId, int latest) {
        return revisionsInUse.of(ownerId).orElseGet(() -> List.of(latest));
    }

    private List<String> deprecatedHeld(UUID ownerId, Map<UUID, AdminPropertyDefinitionView> properties) {
        Set<UUID> held = propertiesInUse.of(ownerId).map(PropertiesInUseStore.PropertiesInUseRecord::deprecatedHeld).orElse(Set.of());
        return held.stream().map(properties::get).filter(java.util.Objects::nonNull).map(AdminPropertyDefinitionView::name).sorted().toList();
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
