package org.ntrloc.graph.db;

import org.ntrloc.graph.db.partition.register.CategorySource;
import org.ntrloc.graph.db.partition.authorization.AccessService;
import org.ntrloc.graph.db.partition.authorization.repository.UserGrantsView;
import org.ntrloc.graph.db.partition.process.ProcessAccessible;
import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.ntrloc.graph.projection.CollectionProjectionSpec;
import org.ntrloc.graph.projection.ItemProjectionSpec;
import org.ntrloc.graph.projection.ProjectedItem;
import org.ntrloc.graph.projection.ProjectionEngine;
import org.ntrloc.graph.projection.ProjectionEngine.RenderOptions;
import org.ntrloc.graph.projection.ProjectionResult;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

// Entity Read (docs/ntrloc-architecture-rationalization.md §5): projections, always as someone, so always
// permission-filtered. Resolves the queried type (polymorphically) and the caller's access, then has
// ProjectionEngine project. Never depends on the write side.
//
// @ProcessAccessible: the one bean process scripts can reach, as ${entityReadService} -- for now; process
// collaborators get their own typed, per-process-type facades later (§6.5).
@Service
@ProcessAccessible
public class EntityReadService {

    private final RegisterStoreReader registerStore;
    private final ProjectionEngine projectionEngine;
    private final SchemaService schemaService;
    private final AccessService accessService;
    private final ProjectedUserInfoEnricher userInfoEnricher;
    private final ItemEditReader edit;
    private final ProxyProjection proxies;
    private final DisplayBinaries displayBinaries;
    private final PeeringOrigins origins;

    public EntityReadService(RegisterStoreReader registerStore, ProjectionEngine projectionEngine, SchemaService schemaService,
                             AccessService accessService, ProjectedUserInfoEnricher userInfoEnricher, ItemEditReader edit,
                             ProxyProjection proxies, DisplayBinaries displayBinaries, PeeringOrigins origins) {
        this.origins = origins;
        this.proxies = proxies;
        this.displayBinaries = displayBinaries;
        this.registerStore = registerStore;
        this.projectionEngine = projectionEngine;
        this.schemaService = schemaService;
        this.accessService = accessService;
        this.userInfoEnricher = userInfoEnricher;
        this.edit = edit;
    }

    // Polymorphic by default: itemTypeName resolves to itself plus every descendant (see
    // SchemaService.resolveSupertypeInclusiveItemTypeIds), so a lookup by a supertype name still
    // finds an item that actually exists as a concrete subtype. The permission check runs against
    // the item's *actual* type, not the queried name -- what matters is whether this principal can
    // read the concrete data being returned, not the root of however it was searched for.
    @PreAuthorize("#principal != null")
    public Optional<ProjectedItem> project(ItemProjectionSpec spec, String binaryBaseUrl, NtrlocPrincipal principal) {
        return project(spec, binaryBaseUrl, accessService.getUserGrants(principal));
    }

    /** As project(spec, binaryBaseUrl, principal), as the user these grants are for. */
    @PreAuthorize("#grants != null")
    public Optional<ProjectedItem> project(ItemProjectionSpec spec, String binaryBaseUrl, UserGrantsView grants) {
        return project(spec, binaryBaseUrl, grants, CategorySource.Live.INSTANCE);
    }

    /** As project(spec, binaryBaseUrl, grants), with items' categories read from `categories` (a sandbox's). */
    @PreAuthorize("#grants != null")
    public Optional<ProjectedItem> project(ItemProjectionSpec spec, String binaryBaseUrl, UserGrantsView grants, CategorySource categories) {
        boolean displayBinary = Boolean.TRUE.equals(spec.includeDisplayBinary());
        UUID rootItemTypeId = resolveItemTypeId(spec.itemTypeName());
        Set<UUID> allowedItemTypeIds = schemaService.resolveSupertypeInclusiveItemTypeIds(rootItemTypeId);

        Optional<UUID> actualItemTypeId = registerStore.findItemTypeId(spec.itemId());
        if (actualItemTypeId.isEmpty()) {
            // Not held here: an item of a referenced type never is, nor one of a placeholder type its source didn't send.
            // Either is read at its source, with the links asked for on it (peering, §11.12).
            for (UUID typeId : allowedItemTypeIds) {
                requireReadAccess(grants, typeId, spec.itemTypeName());
                Optional<ProjectedItem> reached = proxies.reach(typeId, spec.itemTypeName(), spec.itemId(), grants, displayBinary, spec.links());
                if (reached.isPresent()) {
                    return (displayBinary ? displayBinaries.add(reached, DisplayBinaries.Widening.NONE) : reached)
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
        // ProjectionEngine.projectOne's own comment on why this lives here, not in a
        // query-level semi-join.
        Supplier<Set<UUID>> categoryIds = memoized(() -> registerStore.getCategoryIdsForItem(spec.itemId(), categories));
        if (!grants.mayReadItem(categoryIds)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown item type: " + spec.itemTypeName());
        }
        // Where the item and its links stand against their revisions, and what may be edited on them: single-item
        // projections only (decisions 11, 40), always; their permissions are rendered for that and replaced by it.
        // Proxies are filled in after user info (whose pass rebuilds items) and before edit annotation (which keeps them).
        // A display binary, when asked for, is worked out last: from what was projected, widened to load its property.
        DisplayBinaries.Widening widening = displayBinary ? displayBinaries.widen(spec.properties()) : DisplayBinaries.Widening.NONE;
        Optional<ProjectedItem> projected = proxies.resolve(userInfoEnricher.enrich(projectionEngine.projectOne(actualItemTypeId.get(), spec.itemId(), binaryBaseUrl,
                new RenderOptions(spec.links(), grants, true, Boolean.TRUE.equals(spec.includeStates()),
                        displayBinary ? widening.properties() : spec.properties(), categories, true))), grants, spec.links(), displayBinary);
        return (displayBinary ? displayBinaries.add(projected, widening) : projected).map(item -> edit.annotate(item, grants, categoryIds));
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

    @PreAuthorize("#principal != null")
    public ProjectionResult project(CollectionProjectionSpec spec, String binaryBaseUrl, NtrlocPrincipal principal) {
        return project(spec, binaryBaseUrl, accessService.getUserGrants(principal));
    }

    /** As project(spec, binaryBaseUrl, principal), as the user these grants are for. */
    @PreAuthorize("#grants != null")
    public ProjectionResult project(CollectionProjectionSpec spec, String binaryBaseUrl, UserGrantsView grants) {
        return project(spec, binaryBaseUrl, grants, CategorySource.Live.INSTANCE);
    }

    /** As project(spec, binaryBaseUrl, grants), with items' categories read from `categories` (a sandbox's). */
    @PreAuthorize("#grants != null")
    public ProjectionResult project(CollectionProjectionSpec spec, String binaryBaseUrl, UserGrantsView grants, CategorySource categories) {
        Set<UUID> itemTypeIds = resolveItemTypeIds(spec);

        // A *partial* drop (some branches unreadable, at least one isn't) proceeds silently --
        // a principal who can't read one specific subtype should still see every other branch of a
        // polymorphic query, not have the whole query fail. But if filtering leaves nothing
        // readable at all, that has to behave exactly like the pre-existing single-type case
        // already tested and relied on (AuthorizationEndpointsIntegrationTest): 404, not an empty
        // 200 -- an empty-but-200 response would leak "something exists here, you're just not
        // allowed to see it," which is exactly what the existing 404-not-403 principle exists to
        // avoid. requireReadAccess below reuses that exact same signal for the "nothing readable"
        // case, single-type or not.
        Set<UUID> readableItemTypeIds = itemTypeIds.stream()
                .filter(grants::mayReadItemType)
                .collect(Collectors.toSet());
        if (readableItemTypeIds.isEmpty()) {
            String queriedName = spec.itemTypeName() != null ? spec.itemTypeName() : spec.traitName();
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown item type: " + queriedName);
        }

        // The common case (a type with no descendants, queried by name) goes through the existing,
        // proven single-table path unchanged -- projectAcrossTypes only engages once polymorphism
        // is actually in play, not on every request.
        // A type lent to this domain as a referenced or placeholder type has its values at its source, so it's searched
        // there (peering, §11.12). A search spanning such a type and others can't be answered yet.
        boolean displayBinary = Boolean.TRUE.equals(spec.includeDisplayBinary());
        Set<UUID> lent = readableItemTypeIds.stream().filter(origins::isForeignType).collect(Collectors.toSet());
        if (!lent.isEmpty()) {
            if (readableItemTypeIds.size() > 1) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "A search can't yet span a type lent by another domain and other types");
            }
            ProjectionResult found = proxies.search(lent.iterator().next(), spec, grants, displayBinary);
            return displayBinary ? displayBinaries.add(found, DisplayBinaries.Widening.NONE) : found;
        }

        // A display binary, when asked for, is worked out last: from what was projected, widened to load its property.
        DisplayBinaries.Widening widening = displayBinary ? displayBinaries.widen(spec.properties()) : DisplayBinaries.Widening.NONE;
        CollectionProjectionSpec loaded = widening.added().isEmpty() ? spec : spec.withProperties(widening.properties());
        ProjectionResult projected = proxies.resolve(userInfoEnricher.enrich(readableItemTypeIds.size() == 1
                ? projectionEngine.project(readableItemTypeIds.iterator().next(), loaded, binaryBaseUrl, grants, categories)
                : projectionEngine.projectAcrossTypes(readableItemTypeIds, loaded, binaryBaseUrl, grants, categories)), grants, spec.links(), displayBinary);
        return displayBinary ? displayBinaries.add(projected, widening) : projected;
    }

    // Exactly one of itemTypeName/traitName must be set; resolves to the set of concrete item-type
    // ids the query should span -- itself plus every descendant for a supertype root, or every
    // implementer (direct or inherited) for a trait.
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
