/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ValidationError;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.ntrloc.graph.inventory.item.ledger.ItemLinkEndpoint;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.springframework.stereotype.Component;

// Turns a link create (an item, its type's name for the link, and a target) into its link type and both concrete
// endpoints: the item at the perspective named, the target at the link's far end -- the same perspective, for a
// symmetric link -- which the target's type must have. Problems are added to the caller's error list, in
// MutationRequestProcessor's accumulate-everything style.
@Component
class ItemLinkEndpointResolver {

    record ResolvedLink(UUID linkTypeId, ItemLinkEndpoint first, ItemLinkEndpoint second) {}

    private record ResolvedItem(UUID itemId, UUID itemTypeId) {}

    private final SchemaService schemaService;
    private final RegisterStoreReader registerStore;

    ItemLinkEndpointResolver(SchemaService schemaService, RegisterStoreReader registerStore) {
        this.schemaService = schemaService;
        this.registerStore = registerStore;
    }

    /** refIdToItemId/refIdToItemTypeId: the items created earlier in the same request, by refId. */
    Optional<ResolvedLink> resolve(ItemLinkCreateMutation m, String path, Map<String, UUID> refIdToItemId, Map<String, UUID> refIdToItemTypeId,
                                   List<ValidationError> errors) {
        Optional<ResolvedItem> item = resolveItem(m.item(), path + ".item", refIdToItemId, refIdToItemTypeId, errors);
        Optional<ResolvedItem> target = resolveItem(m.target(), path + ".target", refIdToItemId, refIdToItemTypeId, errors);
        if (m.perspectiveName() == null || m.perspectiveName().isBlank()) {
            errors.add(new ValidationError(path + ".perspectiveName", "A perspective name is needed"));
            return Optional.empty();
        }
        if (item.isEmpty() || target.isEmpty()) return Optional.empty();

        AdminSchemaView schema = schemaService.getAdminSchema();
        List<AdminItemLinkPerspectiveView> named = schema.items().stream().filter(t -> t.id().equals(item.get().itemTypeId())).findFirst()
                .map(t -> t.links() == null ? List.<AdminItemLinkPerspectiveView>of() : t.links().getOrDefault(m.perspectiveName(), List.of()))
                .orElse(List.of());
        if (named.isEmpty()) {
            errors.add(new ValidationError(path + ".perspectiveName", "Unknown perspective: " + m.perspectiveName()));
            return Optional.empty();
        }
        AdminItemLinkPerspectiveView near = named.getFirst();
        Optional<AdminItemLinkPerspectiveView> far = near.symmetric() ? Optional.of(near) : schema.allPerspectives().values().stream()
                .filter(p -> p.linkId().equals(near.linkId()) && !p.id().equals(near.id())).findFirst();
        if (far.isEmpty() || perspectivesOf(schema, target.get().itemTypeId()).stream().noneMatch(p -> p.id().equals(far.get().id()))) {
            errors.add(new ValidationError(path + ".target", "A %s can't be at the far end of '%s'"
                    .formatted(typeName(schema, target.get().itemTypeId()), m.perspectiveName())));
            return Optional.empty();
        }
        return Optional.of(new ResolvedLink(near.linkId(), new ItemLinkEndpoint(near.id(), item.get().itemId()),
                new ItemLinkEndpoint(far.get().id(), target.get().itemId())));
    }

    private Optional<ResolvedItem> resolveItem(ItemReference ref, String path, Map<String, UUID> refIdToItemId,
                                               Map<String, UUID> refIdToItemTypeId, List<ValidationError> errors) {
        if (ref instanceof NewItemReference r) {
            UUID itemId = refIdToItemId.get(r.refId());
            if (itemId == null) {
                errors.add(new ValidationError(path + ".refId", "Unknown refId: " + r.refId()));
                return Optional.empty();
            }
            return Optional.of(new ResolvedItem(itemId, refIdToItemTypeId.get(r.refId())));
        }
        if (ref instanceof ExistingItemReference r) {
            Optional<UUID> type = registerStore.findItemTypeId(r.itemId());
            if (type.isEmpty()) {
                errors.add(new ValidationError(path + ".itemId", "Unknown item: " + r.itemId()));
                return Optional.empty();
            }
            return Optional.of(new ResolvedItem(r.itemId(), type.get()));
        }
        errors.add(new ValidationError(path, "An item is needed"));
        return Optional.empty();
    }

    /** Every perspective an item type has: its own, inherited and from its traits. */
    private static List<AdminItemLinkPerspectiveView> perspectivesOf(AdminSchemaView schema, UUID itemTypeId) {
        return schema.items().stream().filter(t -> t.id().equals(itemTypeId)).findFirst()
                .map(t -> t.links() == null ? List.<AdminItemLinkPerspectiveView>of() : t.links().values().stream().flatMap(List::stream).toList())
                .orElse(List.of());
    }

    private static String typeName(AdminSchemaView schema, UUID itemTypeId) {
        return schema.items().stream().filter(t -> t.id().equals(itemTypeId)).map(AdminItemDefinitionView::name).findFirst().orElse("item");
    }
}
