/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.AttachableBinariesResult;
import org.ntrloc.graph.inventory.item.projection.lang.AttachableBinariesSpec;
import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkedItemsResult;
import org.ntrloc.graph.inventory.item.projection.lang.LinkedItemsSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectionResult;
import org.ntrloc.graph.inventory.item.CategorySource;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.process.ProcessAccessible;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader;
import org.ntrloc.graph.inventory.binary.BinaryReadService;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterRecord;
import org.ntrloc.graph.inventory.binary.BinaryContentStream;
import org.ntrloc.graph.inventory.binary.projection.ProjectedBinary;
import org.ntrloc.graph.inventory.item.AttachableBinariesQuery;
import org.ntrloc.graph.inventory.item.LinkedItemsQuery;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.inventory.item.projection.ItemProjectionEngine.RenderOptions;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Projections, always as someone, so always permission-filtered: resolves the queried type (polymorphically) and the
 * caller's access, and has ItemProjectionEngine project. The one bean process scripts can reach, as ${itemReadService},
 * for now.
 */
@Service
@ProcessAccessible
public class ItemReadService {

    private final RegisterStoreReader registerStore;
    private final ItemProjectionEngine projectionEngine;
    private final SchemaService schemaService;
    private final AccessService accessService;
    private final ProjectedUserInfoEnricher userInfoEnricher;
    private final ItemEditReader edit;
    private final ProxyProjection proxies;
    private final DisplayBinaries displayBinaries;
    private final PeeringOrigins origins;
    private final ItemBinaries itemBinaries;
    private final BinaryLinkRegisterReader binaryLinks;
    private final BinaryReadService binaryRead;
    private final ItemAggregates aggregates;

    /**
     * Creates the service.
     *
     * @param registerStore reads items
     * @param projectionEngine runs projections
     * @param schemaService reads the schema
     * @param accessService reads users' grants
     * @param userInfoEnricher names who made and changed items
     * @param edit works out what may be edited
     * @param proxies resolves proxies at their sources
     * @param displayBinaries adds display binaries
     * @param origins tells proxies from local items
     * @param itemBinaries adds the binaries items hold
     * @param binaryLinks reads item–binary links
     * @param binaryRead reads binaries
     * @param aggregates works out what projections ask of items
     */
    public ItemReadService(RegisterStoreReader registerStore, ItemProjectionEngine projectionEngine, SchemaService schemaService,
                             AccessService accessService, ProjectedUserInfoEnricher userInfoEnricher, ItemEditReader edit,
                             ProxyProjection proxies, DisplayBinaries displayBinaries, PeeringOrigins origins, ItemBinaries itemBinaries,
                             BinaryLinkRegisterReader binaryLinks, BinaryReadService binaryRead, ItemAggregates aggregates) {
        this.binaryRead = binaryRead;
        this.aggregates = aggregates;
        this.origins = origins;
        this.itemBinaries = itemBinaries;
        this.binaryLinks = binaryLinks;
        this.proxies = proxies;
        this.displayBinaries = displayBinaries;
        this.registerStore = registerStore;
        this.projectionEngine = projectionEngine;
        this.schemaService = schemaService;
        this.accessService = accessService;
        this.userInfoEnricher = userInfoEnricher;
        this.edit = edit;
    }

    /**
     * One item, found by its type or any supertype; access is checked against its actual type.
     *
     * @param spec the projection
     * @param binaryBaseUrl the base of binary addresses
     * @param principal the user
     * @return the item, or empty if it isn't there or they may not read it
     */
    @PreAuthorize("#principal != null")
    public Optional<ProjectedItem> project(ItemProjectionSpec spec, String binaryBaseUrl, NtrlocPrincipal principal) {
        return project(spec, binaryBaseUrl, accessService.getUserGrants(principal));
    }

    /**
     * As project(spec, binaryBaseUrl, principal), as the user these grants are for.
     *
     * @param spec the projection
     * @param binaryBaseUrl the base of binary addresses
     * @param grants the user's grants
     * @return the item, or empty
     */
    @PreAuthorize("#grants != null")
    public Optional<ProjectedItem> project(ItemProjectionSpec spec, String binaryBaseUrl, UserGrantsView grants) {
        return project(spec, binaryBaseUrl, grants, CategorySource.Live.INSTANCE);
    }

    /**
     * As project(spec, binaryBaseUrl, grants), with items' categories read from {@code categories} (a sandbox's).
     *
     * @param spec the projection
     * @param binaryBaseUrl the base of binary addresses
     * @param grants the user's grants
     * @param categories where items' categories come from
     * @return the item, or empty
     */
    @PreAuthorize("#grants != null")
    public Optional<ProjectedItem> project(ItemProjectionSpec spec, String binaryBaseUrl, UserGrantsView grants, CategorySource categories) {
        boolean displayBinary = Boolean.TRUE.equals(spec.includeDisplayBinary());
        UUID rootItemTypeId = resolveItemTypeId(spec.itemTypeName());
        Set<UUID> allowedItemTypeIds = schemaService.resolveSupertypeInclusiveItemTypeIds(rootItemTypeId);

        Optional<UUID> actualItemTypeId = registerStore.findItemTypeId(spec.itemId());
        if (actualItemTypeId.isEmpty()) {
            // Not held here: an item of a referenced type never is, nor one of a placeholder type its source didn't
            // send. Either is read at its source, with the links asked for on it.
            for (UUID typeId : allowedItemTypeIds) {
                requireReadAccess(grants, typeId, spec.itemTypeName());
                Optional<ProjectedItem> reached = proxies.reach(typeId, spec.itemTypeName(), spec.itemId(), grants, displayBinary, spec.links());
                if (reached.isPresent()) {
                    return (displayBinary ? displayBinaries.add(reached, grants, categories, binaryBaseUrl) : reached)
                            .map(item -> edit.annotate(item, grants, Set::of));
                }
            }
            return Optional.empty();
        }
        if (!allowedItemTypeIds.contains(actualItemTypeId.get())) {
            return Optional.empty();
        }
        requireReadAccess(grants, actualItemTypeId.get(), spec.itemTypeName());
        // Instance-level check, separate from the type-level one above -- cheaper to check before
        // fetching the item's own (possibly large) properties than to fetch first and discard; see
        // ItemProjectionEngine.projectOne's own comment on why this lives here, not in a
        // query-level semi-join.
        Supplier<Set<UUID>> categoryIds = memoized(() -> registerStore.getCategoryIdsForItem(spec.itemId(), categories));
        if (!grants.mayReadItem(categoryIds)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown item type: " + spec.itemTypeName());
        }
        // Where the item and its links stand against their revisions, and what may be edited on them: single-item
        // projections only, always; their permissions are rendered for that and replaced by it.
        // Proxies are filled in after user info (whose pass rebuilds items) and before edit annotation (which keeps them).
        Optional<ProjectedItem> projected = proxies.resolve(userInfoEnricher.enrich(projectionEngine.projectOne(actualItemTypeId.get(), spec.itemId(),
                new RenderOptions(spec.links(), grants, true, Boolean.TRUE.equals(spec.includeStates()),
                        spec.properties(), categories, true))), grants, spec.links(), displayBinary);
        return (displayBinary ? displayBinaries.add(projected, grants, categories, binaryBaseUrl) : projected)
                .map(item -> itemBinaries.add(List.of(item), spec.binaries(), allowedItemTypeIds, grants, categories, binaryBaseUrl).getFirst())
                .map(item -> edit.annotate(item, grants, categoryIds))
                .map(item -> spec.aggregates() == null || spec.aggregates().isEmpty() ? item
                        : item.withAggregates(aggregates.of(spec.itemId(), actualItemTypeId.get(), spec.aggregates(), grants, categories)));
    }

    private static <T> Supplier<T> memoized(Supplier<T> supplier) {
        return new Supplier<>() {
            private T value;

            @Override
            public T get() {
                if (value == null) value = supplier.get();
                return value;
            }
        };
    }

    /**
     * A collection projection, as this user.
     *
     * @param spec the projection
     * @param binaryBaseUrl the base of binary addresses
     * @param principal the user
     * @return the page of items
     */
    @PreAuthorize("#principal != null")
    public ProjectionResult project(CollectionProjectionSpec spec, String binaryBaseUrl, NtrlocPrincipal principal) {
        return project(spec, binaryBaseUrl, accessService.getUserGrants(principal));
    }

    /**
     * As project(spec, binaryBaseUrl, principal), as the user these grants are for.
     *
     * @param spec the projection
     * @param binaryBaseUrl the base of binary addresses
     * @param grants the user's grants
     * @return the page of items
     */
    @PreAuthorize("#grants != null")
    public ProjectionResult project(CollectionProjectionSpec spec, String binaryBaseUrl, UserGrantsView grants) {
        return project(spec, binaryBaseUrl, grants, CategorySource.Live.INSTANCE);
    }

    /**
     * As project(spec, binaryBaseUrl, grants), with items' categories read from {@code categories} (a sandbox's).
     *
     * @param spec the projection
     * @param binaryBaseUrl the base of binary addresses
     * @param grants the user's grants
     * @param categories where items' categories come from
     * @return the page of items
     */
    @PreAuthorize("#grants != null")
    public ProjectionResult project(CollectionProjectionSpec spec, String binaryBaseUrl, UserGrantsView grants, CategorySource categories) {
        Set<UUID> itemTypeIds = resolveItemTypeIds(spec);

        // Types the caller can't read are dropped silently, but if none is left, it's a 404, never an empty 200 that
        // would say something's there.
        Set<UUID> readableItemTypeIds = itemTypeIds.stream()
                .filter(grants::mayReadItemType)
                .collect(Collectors.toSet());
        if (readableItemTypeIds.isEmpty()) {
            String queriedName = spec.itemTypeName() != null ? spec.itemTypeName() : spec.traitName();
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown item type: " + queriedName);
        }

        // A single type takes the single-table path. A referenced or placeholder type lent to this domain is searched
        // at its source; a search spanning one and other types can't be answered yet. A materialized type is searched
        // here.
        boolean displayBinary = Boolean.TRUE.equals(spec.includeDisplayBinary());
        Set<UUID> lent = readableItemTypeIds.stream().filter(id -> origins.isForeignType(id) && !origins.isMaterialized(id))
                .collect(Collectors.toSet());
        if (!lent.isEmpty()) {
            if (readableItemTypeIds.size() > 1) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "A search can't yet span a type lent by another domain and other types");
            }
            ProjectionResult found = proxies.search(lent.iterator().next(), spec, grants, displayBinary);
            return displayBinary ? displayBinaries.add(found, grants, categories, binaryBaseUrl) : found;
        }

        ProjectionResult projected = proxies.resolve(userInfoEnricher.enrich(readableItemTypeIds.size() == 1
                ? projectionEngine.project(readableItemTypeIds.iterator().next(), spec, grants, categories)
                : projectionEngine.projectAcrossTypes(readableItemTypeIds, spec, grants, categories)), grants, spec.links(), displayBinary);
        ProjectionResult shown = displayBinary ? displayBinaries.add(projected, grants, categories, binaryBaseUrl) : projected;
        return new ProjectionResult(itemBinaries.add(shown.items(), spec.binaries(), readableItemTypeIds, grants, categories, binaryBaseUrl),
                shown.totalCount(), shown.facetedCount(), shown.facets(), shown.stateMachineFacets());
    }

    /**
     * The items holding a binary that the caller may see holding it: items of types they may read, through a binary
     * link they may read on one of the item's categories. Both are applied in the query, so the page and the count are
     * the caller's own.
     *
     * @param spec which binary, and which page
     * @param principal the caller
     * @return the page of items
     */
    @PreAuthorize("#principal != null")
    public LinkedItemsResult linkedItems(LinkedItemsSpec spec, NtrlocPrincipal principal) {
        UserGrantsView grants = accessService.getUserGrants(principal);
        if (spec.binaryId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A binaryId is needed");
        int offset = spec.offset() == null || spec.offset() < 0 ? 0 : spec.offset();
        int limit = spec.limit() == null ? 50 : Math.clamp(spec.limit(), 1, 200);
        List<AdminItemDefinitionView> types = schemaService.getAdminSchema().items();
        Set<UUID> typeIds = spec.itemTypeName() == null
                ? types.stream().map(AdminItemDefinitionView::id).collect(Collectors.toSet())
                : schemaService.resolveSupertypeInclusiveItemTypeIds(resolveItemTypeId(spec.itemTypeName()));
        typeIds = typeIds.stream().filter(grants::mayReadItemType).collect(Collectors.toSet());
        Set<UUID> typesFinal = typeIds;
        Set<UUID> perspectiveIds = spec.binaryLink() == null ? null : types.stream().filter(t -> typesFinal.contains(t.id()))
                .map(t -> t.binaryLinks().get(spec.binaryLink())).filter(Objects::nonNull)
                .map(AdminBinaryLinkPerspectiveView::id).collect(Collectors.toSet());
        if (perspectiveIds != null && perspectiveIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No binary link '" + spec.binaryLink() + "' here");
        }
        var page = binaryLinks.linkedItems(new LinkedItemsQuery(spec.binaryId(), perspectiveIds, typeIds, grants.binaryLinkReadThrough(),
                offset, limit));
        Map<UUID, String> typeNames = types.stream().collect(Collectors.toMap(AdminItemDefinitionView::id, AdminItemDefinitionView::name));
        Map<UUID, String> linkNames = new HashMap<>();
        types.forEach(t -> t.binaryLinks().forEach((name, p) -> linkNames.put(p.id(), name)));
        List<LinkedItemsResult.LinkedItem> items = page.items().stream().map(found -> new LinkedItemsResult.LinkedItem(found.itemId(),
                typeNames.get(found.itemTypeId()), displayLabel(found.itemTypeId(), found.itemId(), grants),
                linkNames.get(found.perspectiveId()), found.linkId())).toList();
        return new LinkedItemsResult(items, page.total());
    }

    /**
     * The binaries the caller could attach through one of an item type's binary links (AttachableBinariesSpec): those held
     * by items of types they may read, through binary links they may read on one of the item's categories, and those
     * they uploaded themselves -- of the type or trait the binary link accepts. Rights are applied in the query, so the
     * page and the count are the caller's own.
     *
     * @param spec which binary link, and which page
     * @param binaryBaseUrl the base of binary addresses
     * @param principal the caller
     * @return the page of binaries
     */
    @PreAuthorize("#principal != null")
    public AttachableBinariesResult attachableBinaries(AttachableBinariesSpec spec, String binaryBaseUrl, NtrlocPrincipal principal) {
        UserGrantsView grants = accessService.getUserGrants(principal);
        if (spec.itemTypeName() == null || spec.binaryLink() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An itemTypeName and a binaryLink are needed");
        }
        int offset = spec.offset() == null || spec.offset() < 0 ? 0 : spec.offset();
        int limit = spec.limit() == null ? 50 : Math.clamp(spec.limit(), 1, 200);
        List<AdminItemDefinitionView> types = schemaService.getAdminSchema().items();
        AdminBinaryLinkPerspectiveView perspective = types.stream().filter(t -> t.name().equals(spec.itemTypeName())).findFirst()
                .map(t -> t.binaryLinks().get(spec.binaryLink()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "No binary link '" + spec.binaryLink() + "' on '" + spec.itemTypeName() + "'"));
        Set<UUID> typeIds = types.stream().map(AdminItemDefinitionView::id).filter(grants::mayReadItemType).collect(Collectors.toSet());
        Set<UUID> binaryTypes = perspective.accepts() == null ? null : binaryRead.typesAccepted(perspective.accepts());
        var page = binaryLinks.attachable(new AttachableBinariesQuery(typeIds, grants.binaryLinkReadThrough(), principal.id(), binaryTypes,
                offset, limit));
        Map<UUID, ProjectedBinary> projected = userInfoEnricher.enrichBinaries(binaryRead.each(
                page.binaries().stream().map(AttachableBinariesQuery.Found::binaryId).collect(Collectors.toSet()), null, null));
        // Each fetched where the caller sees it held, or else as their upload.
        List<ProjectedBinary> found = page.binaries().stream()
                .filter(f -> projected.containsKey(f.binaryId()))
                .map(f -> projected.get(f.binaryId()).withUrls(id -> f.itemId() == null
                        ? BinaryContentPaths.upload(binaryBaseUrl, id) : BinaryContentPaths.held(binaryBaseUrl, f.itemId(), f.linkId())))
                .toList();
        return new AttachableBinariesResult(found, page.more());
    }

    /**
     * The content of the binary the item holds through this binary link, or (binaryId given) of one reached from it
     * through binary–binary links: if the caller may read the item, and that binary link on one of its categories.
     * Empty otherwise, alike for what isn't there and what they may not see.
     *
     * @param itemId the item
     * @param linkId the binary link
     * @param binaryId a binary reached from the one held; null for the one held
     * @param principal the caller
     * @return the content, or empty
     * @throws IOException when the content can't be read
     */
    @PreAuthorize("#principal != null")
    public Optional<BinaryContentStream> binaryContent(UUID itemId, UUID linkId, @Nullable UUID binaryId, NtrlocPrincipal principal)
            throws IOException {
        UserGrantsView grants = accessService.getUserGrants(principal);
        Optional<BinaryLinkRegisterRecord> link = binaryLinks.find(linkId).filter(l -> l.itemId().equals(itemId));
        if (link.isEmpty()) return Optional.empty();
        Optional<UUID> itemTypeId = registerStore.findItemTypeId(itemId);
        Supplier<Set<UUID>> categories = memoized(() -> registerStore.getCategoryIdsForItem(itemId));
        if (itemTypeId.isEmpty() || !grants.mayReadItemType(itemTypeId.get()) || !grants.mayReadItem(categories)
                || !grants.mayReadBinaryLink(categories, link.get().perspectiveId())) {
            return Optional.empty();
        }
        UUID root = link.get().binaryId();
        if (binaryId != null && !binaryRead.reaches(root, binaryId)) return Optional.empty();
        return binaryRead.content(binaryId == null ? root : binaryId);
    }

    private String displayLabel(UUID itemTypeId, UUID itemId, UserGrantsView grants) {
        return projectionEngine.projectOne(itemTypeId, itemId, new RenderOptions(Map.of(), grants, false, false, null))
                .map(ProjectedItem::displayLabel).orElse(itemId.toString());
    }

    /**
     * Exactly one of itemTypeName/traitName must be set; resolves to the set of concrete item-type ids the query should
     * span -- itself plus every descendant for a supertype root, or every implementer (direct or inherited) for a
     * trait.
     */
    private Set<UUID> resolveItemTypeIds(CollectionProjectionSpec spec) {
        boolean hasItemType = spec.itemTypeName() != null && !spec.itemTypeName().isBlank();
        boolean hasTrait = spec.traitName() != null && !spec.traitName().isBlank();
        if (hasItemType == hasTrait) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Specify exactly one of itemTypeName or traitName");
        }
        if (hasItemType) {
            return schemaService.resolveSupertypeInclusiveItemTypeIds(resolveItemTypeId(spec.itemTypeName()));
        }
        return schemaService.resolveTraitImplementerItemTypeIds(resolveTraitId(spec.traitName()));
    }

    private UUID resolveTraitId(String traitName) {
        return schemaService.getAdminSchema().traits().stream()
                .filter(t -> t.name().equals(traitName))
                .map(t -> t.id())
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown trait: " + traitName));
    }

    private static void requireReadAccess(UserGrantsView grants, UUID itemTypeId, String itemTypeName) {
        if (!grants.mayReadItemType(itemTypeId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown item type: " + itemTypeName);
        }
    }

    private UUID resolveItemTypeId(String itemTypeName) {
        return schemaService.getAdminSchema().items().stream()
                .filter(item -> item.name().equals(itemTypeName))
                .map(item -> item.id())
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Unknown item type: " + itemTypeName));
    }
}
