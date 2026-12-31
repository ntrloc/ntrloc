/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkMutationResult;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryReference;
import org.ntrloc.graph.inventory.item.mutation.lang.FileBinaryReference;
import org.ntrloc.graph.inventory.item.mutation.lang.IdBinaryReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationOperation;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ValidationError;
import org.ntrloc.graph.configuration.access.role.RoleChecks;
import org.ntrloc.graph.inventory.binary.BinaryProvenance;
import org.ntrloc.graph.inventory.binary.BinaryReadService;
import org.ntrloc.graph.inventory.binary.BinaryRecord;
import org.ntrloc.graph.configuration.schema.binarytype.BinarySchema;
import org.ntrloc.graph.configuration.schema.binarytype.BinarySchemaService;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTrait;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryType;
import org.ntrloc.graph.inventory.item.ledger.BinaryLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.BinaryLinkDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.BinaryLinkUpdateEntry;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterRecord;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor.RequestState;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The item–binary link part of a mutation request, apart from items and item
 * links: an item holds a root binary of the type or trait its binary link accepts, with the link's properties, under the
 * principal's roles, within the binary link's cardinality.
 */
@Component
class BinaryLinkMutations {

    private static final String ITEM_PATH = ".item";
    private static final String BINARY_PATH = ".binary";
    private static final String LINK_ID_PATH = ".linkId";

    private static final String PROPERTIES = ".properties";

    private final SchemaService schemaService;
    private final RegisterStoreReader registerStore;
    private final BinaryLinkRegisterReader binaryLinks;
    private final BinaryReadService binaryRead;
    private final BinarySchemaService binarySchema;
    private final PropertyValidator propertyValidator;
    private final RoleChecks roleChecks;
    private final AccessService accessService;
    private final NoOpMutationFilter noOpFilter;

    BinaryLinkMutations(SchemaService schemaService, RegisterStoreReader registerStore, BinaryLinkRegisterReader binaryLinks,
                        BinaryReadService binaryRead, BinarySchemaService binarySchema, PropertyValidator propertyValidator,
                        RoleChecks roleChecks, AccessService accessService, org.ntrloc.graph.peering.PeeringOrigins peeringOrigins,
                        NoOpMutationFilter noOpFilter) {
        this.accessService = accessService;
        this.noOpFilter = noOpFilter;
        this.peeringOrigins = peeringOrigins;
        this.schemaService = schemaService;
        this.registerStore = registerStore;
        this.binaryLinks = binaryLinks;
        this.binaryRead = binaryRead;
        this.binarySchema = binarySchema;
        this.propertyValidator = propertyValidator;
        this.roleChecks = roleChecks;
    }

    /** An item and binary link perspective, for counting how many binaries the item holds through it. */
    record Holding(UUID itemId, UUID perspectiveId) {}

    private final org.ntrloc.graph.peering.PeeringOrigins peeringOrigins;

    /**
     * Peering: a proxy's binaries are its source's, held here only as received; a received binary link comes and goes
     * only through the journal.
     */
    private boolean foreign(@org.springframework.lang.Nullable UUID itemId, @org.springframework.lang.Nullable UUID linkId, String path,
                            List<ValidationError> errors) {
        var link = linkId == null ? Optional.<org.ntrloc.graph.peering.ForeignOrigin>empty() : peeringOrigins.linkOrigin(linkId);
        var item = itemId == null ? Optional.<org.ntrloc.graph.peering.ForeignOrigin>empty() : peeringOrigins.itemOrigin(itemId);
        link.or(() -> item).ifPresent(o -> errors.add(new ValidationError(path, (link.isPresent() ? "This binary link" : "This item")
                + " is from source '" + o.source() + "', so its binaries can't be changed here")));
        return link.isPresent() || item.isPresent();
    }

    void process(List<BinaryLinkMutation> mutations, RequestState state) {
        // A create may come before the delete that frees the link it would otherwise be (an upsert of).
        mutations.stream().filter(BinaryLinkDeleteMutation.class::isInstance).map(BinaryLinkDeleteMutation.class::cast)
                .map(BinaryLinkDeleteMutation::linkId).filter(java.util.Objects::nonNull).forEach(state.deletingBinaryLinks::add);
        for (int i = 0; i < mutations.size(); i++) {
            String path = "binaryLinks[%d]".formatted(i);
            switch (mutations.get(i)) {
                case BinaryLinkCreateMutation m -> create(m, path, state);
                case BinaryLinkUpdateMutation m -> update(m, path, state);
                case BinaryLinkDeleteMutation m -> delete(m, path, state);
            }
        }
        checkCardinality(state);
    }

    /**
     * Whether what a create attaches may be: a file yet to be uploaded only while checking; a stored binary when the user
     * can see it and the binary link accepts it.
     */
    private boolean attachable(BinaryReference binary, @Nullable UUID binaryId, AdminBinaryLinkPerspectiveView perspective, String path,
                               RequestState state) {
        if (binary instanceof FileBinaryReference(String name)) {
            if (state.checking) return true;
            state.errors.add(new ValidationError(path + BINARY_PATH, "'" + name + "' isn't uploaded yet: upload it, then attach it by id"));
            return false;
        }
        if (!visible(binaryId, state)) {
            state.errors.add(new ValidationError(path + BINARY_PATH, "Unknown binary: " + binaryId));
            return false;
        }
        return acceptable(binaryId, perspective, path + BINARY_PATH, state.errors);
    }

    /** Whether the user may attach: to a new item, checked with the item (noted here); to an existing one, under its roles now. */
    private boolean mayAttach(boolean isNew, UUID itemId, UUID itemTypeId, AdminBinaryLinkPerspectiveView perspective, Map<UUID, Object> properties,
                              String path, RequestState state) {
        UUID linkTypeId = perspective.linkId();
        if (isNew) {
            state.newItemBinaryLinks.computeIfAbsent(itemId, k -> new ArrayList<>())
                    .add(new RoleChecks.ProposedBinaryLink(perspective.id(), linkTypeId, properties));
            return true;
        }
        return allowed(state.principal, new RoleChecks.ProposedBinaryLinkChange(RoleChecks.LinkChange.ADD, itemId, itemTypeId,
                perspective.id(), linkTypeId, properties), path, "attach this binary", state.errors);
    }

    private void create(BinaryLinkCreateMutation m, String path, RequestState state) {
        List<ValidationError> errors = state.errors;
        Optional<UUID> itemId = itemId(m.item(), path, state);
        if (itemId.isEmpty()) return;
        boolean isNew = state.newItems.containsKey(itemId.get());
        if (!isNew && foreign(itemId.get(), null, path + ITEM_PATH, errors)) return;
        UUID itemTypeId = isNew ? state.newItems.get(itemId.get()).itemTypeId() : registerStore.findItemTypeId(itemId.get()).orElse(null);
        AdminItemDefinitionView type = itemType(itemTypeId);
        if (type == null) {
            errors.add(new ValidationError(path + ITEM_PATH, "Unknown item"));
            return;
        }
        AdminBinaryLinkPerspectiveView perspective = m.perspectiveName() == null ? null : type.binaryLinks().get(m.perspectiveName());
        if (perspective == null) {
            errors.add(new ValidationError(path + ".perspectiveName", "Item type '" + type.name() + "' has no binary link '" + m.perspectiveName() + "'"));
            return;
        }
        // A file yet to be uploaded counts when checking, so a binary link's minimum can be met by it; a write needs the binary.
        UUID binaryId = m.binary() instanceof IdBinaryReference(UUID id) ? id : null;
        if (!attachable(m.binary(), binaryId, perspective, path, state)) return;
        UUID linkTypeId = perspective.linkId();
        Map<UUID, Object> properties = propertyValidator.resolveBinaryLinkPropertyIds(linkTypeId, m.properties(), path + PROPERTIES, errors);
        propertyValidator.checkRequiredBinaryLinkProperties(linkTypeId, m.properties(), path + PROPERTIES, errors);
        if (!isNew && binaryId != null) {
            Optional<UUID> existing = noOpFilter.existingBinaryLink(itemId.get(), perspective.id(), binaryId, state.deletingBinaryLinks);
            if (existing.isPresent()) {
                upsert(existing.get(), itemId.get(), itemTypeId, perspective, properties, path, state);
                return;
            }
        }
        if (!mayAttach(isNew, itemId.get(), itemTypeId, perspective, properties, path, state)) return;
        state.recordBinaryLinkDelta(new Holding(itemId.get(), perspective.id()), path, +1);
        if (binaryId == null) return;
        UUID linkId = UUID.randomUUID();
        state.entries.add(new BinaryLinkCreateEntry(linkId, linkTypeId, perspective.id(), itemId.get(), binaryId, properties));
        state.binaryLinkResults.add(new BinaryLinkMutationResult(linkId, MutationOperation.CREATE));
    }

    /**
     * Attaching a binary an item already holds through a binary link holding at most one is an upsert: that link takes
     * the create's properties, the count is unchanged, and the create is reported as made, with that link's id.
     */
    private void upsert(UUID linkId, UUID itemId, UUID itemTypeId, AdminBinaryLinkPerspectiveView perspective, Map<UUID, Object> properties,
                        String path, RequestState state) {
        if (!properties.isEmpty() && !allowed(state.principal, new RoleChecks.ProposedBinaryLinkChange(RoleChecks.LinkChange.UPDATE, itemId,
                itemTypeId, perspective.id(), perspective.linkId(), properties), path, "change this binary link", state.errors)) {
            return;
        }
        state.entries.add(new BinaryLinkUpdateEntry(linkId, properties));
        state.binaryLinkResults.add(new BinaryLinkMutationResult(linkId, MutationOperation.CREATE));
    }

    private void update(BinaryLinkUpdateMutation m, String path, RequestState state) {
        Optional<BinaryLinkRegisterRecord> link = m.linkId() == null ? Optional.empty() : binaryLinks.find(m.linkId());
        if (link.isEmpty()) {
            state.errors.add(new ValidationError(path + LINK_ID_PATH, "Unknown binary link: " + m.linkId()));
            return;
        }
        BinaryLinkRegisterRecord current = link.get();
        if (foreign(current.itemId(), m.linkId(), path + LINK_ID_PATH, state.errors)) return;
        Map<UUID, Object> properties = propertyValidator.resolveBinaryLinkPropertyIds(current.linkTypeId(), m.properties(), path + PROPERTIES,
                state.errors);
        UUID itemTypeId = registerStore.findItemTypeId(current.itemId()).orElse(null);
        if (!properties.isEmpty() && !allowed(state.principal, change(RoleChecks.LinkChange.UPDATE, current, itemTypeId, properties),
                path, "change this binary link", state.errors)) {
            return;
        }
        state.entries.add(new BinaryLinkUpdateEntry(m.linkId(), properties));
        state.binaryLinkResults.add(new BinaryLinkMutationResult(m.linkId(), MutationOperation.UPDATE));
    }

    private void delete(BinaryLinkDeleteMutation m, String path, RequestState state) {
        Optional<BinaryLinkRegisterRecord> link = m.linkId() == null ? Optional.empty() : binaryLinks.find(m.linkId());
        if (link.isEmpty()) {
            state.errors.add(new ValidationError(path + LINK_ID_PATH, "Unknown binary link: " + m.linkId()));
            return;
        }
        BinaryLinkRegisterRecord current = link.get();
        if (foreign(current.itemId(), m.linkId(), path + LINK_ID_PATH, state.errors)) return;
        UUID itemTypeId = registerStore.findItemTypeId(current.itemId()).orElse(null);
        if (!allowed(state.principal, change(RoleChecks.LinkChange.REMOVE, current, itemTypeId, Map.of()), path, "detach this binary",
                state.errors)) {
            return;
        }
        if (state.removedBinaryLinks.add(m.linkId())) {
            state.recordBinaryLinkDelta(new Holding(current.itemId(), current.perspectiveId()), path, -1);
        }
        state.entries.add(new BinaryLinkDeleteEntry(m.linkId()));
        state.binaryLinkResults.add(new BinaryLinkMutationResult(m.linkId(), MutationOperation.DELETE));
    }

    private Optional<UUID> itemId(ItemReference reference, String path, RequestState state) {
        UUID itemId = switch (reference) {
            case NewItemReference r -> state.refIdToItemId.get(r.refId());
            case ExistingItemReference r -> r.itemId();
            case null -> null;
        };
        if (itemId == null) {
            state.errors.add(new ValidationError(path + ITEM_PATH, "Unknown item"));
            return Optional.empty();
        }
        if (state.deletedItems.contains(itemId)) {
            state.errors.add(new ValidationError(path + ITEM_PATH, "The item is deleted in this request"));
            return Optional.empty();
        }
        return Optional.of(itemId);
    }

    /**
     * An admin may attach any binary; anyone else one they could see held by an item, or one they uploaded
     * (ItemReadService.attachableBinaries). One they couldn't is unknown to them, as one that doesn't exist is.
     */
    private boolean visible(@Nullable UUID binaryId, RequestState state) {
        if (binaryId == null || state.principal.isAdmin()) return true;
        UserGrantsView grants = accessService.getUserGrants(state.principal);
        Set<UUID> types = schemaService.getAdminSchema().items().stream().map(AdminItemDefinitionView::id)
                .filter(grants::mayReadItemType).collect(Collectors.toSet());
        return binaryLinks.mayAttach(binaryId, types, grants.binaryLinkReadThrough(), state.principal.id());
    }

    /**
     * The binary exists, is a root (an item holds the original; what the system makes from it is reached through it),
     * and is of the binary type or trait the binary link accepts.
     */
    private boolean acceptable(@Nullable UUID binaryId, AdminBinaryLinkPerspectiveView perspective, String path, List<ValidationError> errors) {
        Optional<BinaryRecord> binary = binaryId == null ? Optional.empty() : binaryRead.binary(binaryId);
        if (binary.isEmpty()) {
            errors.add(new ValidationError(path, "Unknown binary: " + binaryId));
            return false;
        }
        if (binary.get().provenance() instanceof BinaryProvenance.MadeBySystem made && made.madeFrom() != null) {
            errors.add(new ValidationError(path, "This binary was made from another; an item holds the original"));
            return false;
        }
        if (perspective.accepts() == null) return true;
        BinarySchema schema = binarySchema.schema();
        Optional<UUID> accepted = schema.type(perspective.accepts()).map(BinaryType::id).or(() -> schema.trait(perspective.accepts()).map(BinaryTrait::id));
        Optional<BinaryType> type = schema.type(binary.get().binaryTypeId());
        if (accepted.isPresent() && type.isPresent() && schema.has(type.get(), accepted.get())) return true;
        errors.add(new ValidationError(path, "'" + findName(perspective) + "' takes a binary of '" + perspective.accepts() + "', not '"
                + type.map(BinaryType::name).orElse("?") + "'"));
        return false;
    }

    private String findName(AdminBinaryLinkPerspectiveView perspective) {
        return schemaService.getAdminSchema().items().stream().flatMap(i -> i.binaryLinks().entrySet().stream())
                .filter(e -> e.getValue().id().equals(perspective.id())).map(Map.Entry::getKey).findFirst().orElse("?");
    }

    /**
     * A change to an existing item's binary link, under one of the principal's editor roles; admins aren't limited by
     * roles.
     */
    private boolean allowed(NtrlocPrincipal principal, RoleChecks.ProposedBinaryLinkChange proposed, String path, String what,
                            List<ValidationError> errors) {
        if (principal.isAdmin()) return true;
        var outcome = roleChecks.checkBinaryLinkChange(principal.id(), principal.groupIds(), proposed,
                registerStore.getCategoryIdsForItem(proposed.itemId()));
        if (outcome.allowed()) return true;
        errors.add(new ValidationError(path, "Not permitted to " + what + ": " + String.join("; ", outcome.reasons())));
        return false;
    }

    private static RoleChecks.ProposedBinaryLinkChange change(RoleChecks.LinkChange change, BinaryLinkRegisterRecord current,
                                                             @Nullable UUID itemTypeId, Map<UUID, Object> properties) {
        return new RoleChecks.ProposedBinaryLinkChange(change, current.itemId(), itemTypeId, current.perspectiveId(), current.linkTypeId(),
                properties);
    }

    /**
     * Each item the request changes the binaries of is left holding as many through each binary link as it allows; a
     * new item, at least as many as it needs, through every one of its type's binary links.
     */
    private void checkCardinality(RequestState state) {
        Map<Holding, Integer> counts = new HashMap<>();
        state.binaryLinkDelta.forEach((holding, change) -> {
            if (change == 0 || state.deletedItems.contains(holding.itemId())) return;
            boolean isNew = state.newItems.containsKey(holding.itemId());
            int before = isNew ? 0 : binaryLinks.counts(Set.of(holding.itemId()), holding.perspectiveId()).getOrDefault(holding.itemId(), 0);
            counts.put(holding, before + change);
        });
        counts.forEach((holding, count) -> perspective(holding.perspectiveId())
                .ifPresent(named -> checkCount(named, count, state.binaryLinkPaths.get(holding), state.errors)));
        state.newItems.forEach((itemId, info) -> checkNewItemHolds(itemId, info.itemTypeId(), info.path(), state));
    }

    private static void checkCount(NamedPerspective named, int count, String path, List<ValidationError> errors) {
        Integer max = named.perspective().maxCardinality();
        if (max != null && count > max) {
            errors.add(new ValidationError(path, "'" + named.name() + "' holds at most " + binaries(max) + "; this would make " + count));
        }
        int min = minOf(named.perspective());
        if (count < min) {
            errors.add(new ValidationError(path, "'" + named.name() + "' needs at least " + binaries(min) + "; this would leave " + count));
        }
    }

    private void checkNewItemHolds(UUID itemId, UUID itemTypeId, String path, RequestState state) {
        AdminItemDefinitionView type = itemType(itemTypeId);
        if (type == null) return;
        type.binaryLinks().forEach((name, perspective) -> {
            int min = minOf(perspective);
            if (min > 0 && !state.binaryLinkDelta.containsKey(new Holding(itemId, perspective.id()))) {
                state.errors.add(new ValidationError(path, "'" + name + "' needs at least " + binaries(min)));
            }
        });
    }

    private static int minOf(AdminBinaryLinkPerspectiveView perspective) {
        return perspective.minCardinality() == null ? 0 : perspective.minCardinality();
    }

    private record NamedPerspective(String name, AdminBinaryLinkPerspectiveView perspective) {}

    private Optional<NamedPerspective> perspective(UUID perspectiveId) {
        return schemaService.getAdminSchema().items().stream().flatMap(i -> i.binaryLinks().entrySet().stream())
                .filter(e -> e.getValue().id().equals(perspectiveId)).findFirst()
                .map(e -> new NamedPerspective(e.getKey(), e.getValue()));
    }

    @Nullable
    private AdminItemDefinitionView itemType(@Nullable UUID itemTypeId) {
        if (itemTypeId == null) return null;
        return schemaService.getAdminSchema().items().stream().filter(i -> i.id().equals(itemTypeId)).findFirst().orElse(null);
    }

    private static String binaries(int n) {
        return n == 1 ? "1 binary" : n + " binaries";
    }
}
