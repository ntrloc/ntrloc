/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.DisplayBinary;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedLink;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectionResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.inventory.binary.BinaryReadService;
import org.ntrloc.graph.inventory.item.BinaryLinkQuery;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterRecord;
import org.ntrloc.graph.inventory.item.CategorySource;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.springframework.stereotype.Component;

/**
 * An item's display binary (SetDisplayBinaryMutation): the binary it holds through its type's display binary link -- its
 * own setting, or its nearest supertype's -- for every item in a projection that asks, at the top or reached through
 * links. Shown only where the caller may read that binary link on one of the item's categories. An item held in another
 * domain keeps the display binary its source sent.
 */
@Component
public class DisplayBinaries {

    private final SchemaService schemaService;
    private final RegisterStoreReader registerStore;
    private final BinaryLinkRegisterReader binaryLinks;
    private final BinaryReadService binaryRead;

    /**
     * Creates the service.
     *
     * @param schemaService reads display binary links
     * @param registerStore reads items
     * @param binaryLinks reads item–binary links
     * @param binaryRead reads binaries
     */
    public DisplayBinaries(SchemaService schemaService, RegisterStoreReader registerStore, BinaryLinkRegisterReader binaryLinks,
                           BinaryReadService binaryRead) {
        this.schemaService = schemaService;
        this.registerStore = registerStore;
        this.binaryLinks = binaryLinks;
        this.binaryRead = binaryRead;
    }

    /**
     * The item, with its display binary, if the caller may read it.
     *
     * @param item the item, if found
     * @param grants the caller's grants
     * @param categories where items' categories come from
     * @param binaryBaseUrl the base of binary addresses
     * @return the item
     */
    public Optional<ProjectedItem> add(Optional<ProjectedItem> item, UserGrantsView grants, CategorySource categories, String binaryBaseUrl) {
        return item.map(found -> add(List.of(found), grants, categories, binaryBaseUrl).getFirst());
    }

    /**
     * The result's items, each with its display binary, if the caller may read it.
     *
     * @param result the result
     * @param grants the caller's grants
     * @param categories where items' categories come from
     * @param binaryBaseUrl the base of binary addresses
     * @return the result
     */
    public ProjectionResult add(ProjectionResult result, UserGrantsView grants, CategorySource categories, String binaryBaseUrl) {
        return new ProjectionResult(add(result.items(), grants, categories, binaryBaseUrl), result.totalCount(), result.facetedCount(),
                result.facets(), result.stateMachineFacets());
    }

    private List<ProjectedItem> add(List<ProjectedItem> items, UserGrantsView grants, CategorySource categories, String binaryBaseUrl) {
        AdminSchemaView schema = schemaService.getAdminSchema();
        Map<UUID, List<UUID>> holdersByPerspective = new HashMap<>();
        Map<UUID, UUID> linkTypeByPerspective = new HashMap<>();
        Map<String, Optional<AdminBinaryLinkPerspectiveView>> byType = new HashMap<>();
        forEachOwn(items, item -> byType.computeIfAbsent(item.itemType(), type -> perspective(schema, type)).ifPresent(perspective -> {
            holdersByPerspective.computeIfAbsent(perspective.id(), k -> new ArrayList<>()).add(item.itemId());
            linkTypeByPerspective.put(perspective.id(), perspective.linkId());
        }));
        Map<UUID, DisplayBinary> shown = holdersByPerspective.isEmpty() ? Map.of()
                : displayBinaries(holdersByPerspective, linkTypeByPerspective, grants, categories, binaryBaseUrl);
        return items.stream().map(item -> withDisplayBinary(item, shown)).toList();
    }

    /**
     * The binary each holder holds through its display binary link, where the caller may read that link: one query per
     * display binary link, and one lookup of the binaries' mime types.
     */
    private Map<UUID, DisplayBinary> displayBinaries(Map<UUID, List<UUID>> holdersByPerspective, Map<UUID, UUID> linkTypeByPerspective,
                                                     UserGrantsView grants, CategorySource categories, String binaryBaseUrl) {
        Map<UUID, Set<UUID>> categoriesByItem = grants.isAdmin() ? Map.of()
                : categoriesOf(holdersByPerspective.values().stream().flatMap(List::stream).collect(java.util.stream.Collectors.toSet()), categories);
        List<BinaryLinkRegisterRecord> found = new ArrayList<>();
        holdersByPerspective.forEach((perspectiveId, holders) -> {
            List<UUID> readable = holders.stream()
                    .filter(id -> grants.mayReadBinaryLink(() -> categoriesByItem.getOrDefault(id, Set.of()), perspectiveId))
                    .distinct().toList();
            if (!readable.isEmpty()) {
                found.addAll(binaryLinks.follow(new BinaryLinkQuery(readable, perspectiveId, linkTypeByPerspective.get(perspectiveId),
                        BinaryLinkQuery.Condition.All.INSTANCE, BinaryLinkQuery.Sort.DEFAULT, 1)));
            }
        });
        if (found.isEmpty()) return Map.of();
        Map<UUID, String> mimeTypes = new HashMap<>();
        binaryRead.binaries(found.stream().map(BinaryLinkRegisterRecord::binaryId).collect(java.util.stream.Collectors.toSet()))
                .forEach((id, binary) -> mimeTypes.put(id, binary.mimeType()));
        Map<UUID, DisplayBinary> byItem = new HashMap<>();
        found.forEach(link -> byItem.put(link.itemId(), new DisplayBinary(link.binaryId().toString(), mimeTypes.get(link.binaryId()),
                BinaryContentPaths.held(binaryBaseUrl, link.itemId(), link.linkId()))));
        return byItem;
    }

    private Map<UUID, Set<UUID>> categoriesOf(Set<UUID> itemIds, CategorySource categories) {
        if (categories == CategorySource.Live.INSTANCE) return registerStore.getCategoryIdsForItems(itemIds);
        Map<UUID, Set<UUID>> byItem = new HashMap<>();
        itemIds.forEach(id -> byItem.put(id, registerStore.getCategoryIdsForItem(id, categories)));
        return byItem;
    }

    /**
     * Every item whose binaries are held here, at the top or reached through links: local items, and copies, whose
     * binaries are received with them. Another proxy's display binary is its source's.
     */
    private static boolean heldHere(ProjectedItem item) {
        return item.proxy() == null || item.proxy().status() == org.ntrloc.graph.inventory.item.projection.lang.ProjectedProxy.Status.HELD;
    }

    private static void forEachOwn(List<ProjectedItem> items, Consumer<ProjectedItem> action) {
        for (ProjectedItem item : items) {
            if (heldHere(item)) action.accept(item);
            item.links().values().forEach(list -> forEachOwn(list.stream().map(ProjectedLink::item).toList(), action));
        }
    }

    private static ProjectedItem withDisplayBinary(ProjectedItem item, Map<UUID, DisplayBinary> shown) {
        Map<String, List<ProjectedLink>> links = new LinkedHashMap<>();
        item.links().forEach((name, list) -> links.put(name, list.stream().map(link -> link.withItem(withDisplayBinary(link.item(), shown))).toList()));
        return item.withDisplayBinary(heldHere(item) ? shown.get(item.itemId()) : item.displayBinary(), links);
    }

    /** The type's display binary link: its own setting, or its nearest supertype's, as the type sees it. */
    private static Optional<AdminBinaryLinkPerspectiveView> perspective(AdminSchemaView schema, String typeName) {
        Map<UUID, AdminItemDefinitionView> byId = new HashMap<>();
        schema.items().forEach(t -> byId.put(t.id(), t));
        AdminItemDefinitionView type = schema.items().stream().filter(t -> t.name().equals(typeName)).findFirst().orElse(null);
        AdminItemDefinitionView owner = type;
        while (owner != null && owner.displayBinaryPerspectiveId() == null) {
            owner = owner.supertypeId() == null ? null : byId.get(owner.supertypeId());
        }
        if (type == null || owner == null) return Optional.empty();
        UUID perspectiveId = owner.displayBinaryPerspectiveId();
        return type.binaryLinks().values().stream().filter(p -> p.id().equals(perspectiveId)).findFirst();
    }
}
