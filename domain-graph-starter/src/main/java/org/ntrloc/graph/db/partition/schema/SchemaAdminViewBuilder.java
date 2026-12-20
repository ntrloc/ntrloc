package org.ntrloc.graph.db.partition.schema;

import org.ntrloc.graph.db.partition.binary.schema.BinarySchema;
import org.ntrloc.graph.db.partition.binary.schema.BinarySchemaService;
import org.ntrloc.graph.db.partition.schema.repository.SchemaRevisionStore;
import org.ntrloc.graph.db.partition.schema.SchemaContentResolver.Contents;
import org.ntrloc.graph.db.partition.schema.SchemaContentResolver.OwnerContents;
import org.ntrloc.graph.db.partition.schema.definition.PropertyContainerKind;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.view.DefinedInView;
import org.ntrloc.graph.db.partition.schema.definition.view.TargetEntityView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminBinaryLinkView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminControlledListView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminLinkView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminStateMachineView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminStateView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminTraitDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminTransitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.PropertyTypeView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.TraitRefView;
import org.ntrloc.graph.db.partition.schema.repository.ControlledListStore;
import org.ntrloc.graph.db.partition.schema.repository.SchemaStore;
import org.ntrloc.graph.db.partition.schema.repository.SchemaStore.ItemRecord;
import org.ntrloc.graph.db.partition.schema.repository.SchemaStore.StateMachineRecord;
import org.ntrloc.graph.db.partition.schema.repository.SchemaStore.StateRecord;
import org.ntrloc.graph.db.partition.schema.repository.SchemaStore.TraitRecord;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// Builds the admin schema projection (full detail for the schema editor) from SchemaStore's
// raw rows, via SchemaContentResolver for the content-resolution logic shared with
// SchemaCalculatedViewBuilder. Split out of the single SchemaViewBuilder that used to build both
// projections -- see SchemaContentResolver's own comment for why.
@Component
class SchemaAdminViewBuilder {

    private final SchemaStore store;
    private final ControlledListStore controlledListStore;
    private final SchemaContentResolver contentResolver;
    private final SchemaRevisionStore revisions;
    private final BinarySchemaService binarySchema;

    SchemaAdminViewBuilder(SchemaStore store, ControlledListStore controlledListStore, SchemaContentResolver contentResolver,
                           SchemaRevisionStore revisions, BinarySchemaService binarySchema) {
        this.store = store;
        this.controlledListStore = controlledListStore;
        this.contentResolver = contentResolver;
        this.revisions = revisions;
        this.binarySchema = binarySchema;
    }

    AdminSchemaView buildAdminSchema() {
        var items  = store.getAllItems();
        var traits = store.getAllTraits();

        // id → name (for resolving perspective targets, which are keyed by item-or-trait id)
        Map<UUID, String> entityNameMap = new HashMap<>();
        items.forEach(i -> entityNameMap.put(i.id(), i.name()));
        traits.forEach(t -> entityNameMap.put(t.id(), t.name()));

        // item ids — used to determine targetKind on link perspectives
        Set<UUID> itemEntityIds = items.stream()
                .map(ItemRecord::id)
                .collect(Collectors.toSet());

        var ownerContents        = contentResolver.loadOwnerContents();
        var perspectivesByEntity = store.getPerspectivesByEntity();
        var binaryLinksByEntity  = binaryLinkViewsByEntity();
        var traitIdsByItem       = store.getTraitIdsByItem();
        var stateMachinesByItem    = store.getStateMachinesByItem();
        var statesByStateMachine   = store.getStatesByStateMachine();
        var transitionsByFromState = store.getTransitionsByFromState();

        Map<UUID, TraitRecord> traitById = traits.stream()
                .collect(Collectors.toMap(TraitRecord::id, t -> t));
        Map<UUID, ItemRecord> itemById = items.stream()
                .collect(Collectors.toMap(ItemRecord::id, i -> i));

        var itemViews = items.stream().map(item -> {
            var traitIds = traitIdsByItem.getOrDefault(item.id(), List.of());
            var traitRefs = traitIds.stream().map(id -> new TraitRefView(traitById.get(id).id(), traitById.get(id).name())).toList();

            // Own contents + trait namespaces + full supertype chain's effective contents
            var allContents = contentResolver.effectiveContents(item, itemById, traitIdsByItem, ownerContents, traitById);

            // Own link perspectives + trait-inherited perspectives + supertype chain's effective links
            var allLinks = effectiveLinksAdmin(item, itemById, perspectivesByEntity, entityNameMap, itemEntityIds, traitIdsByItem, traitById);

            // Own state machines + full supertype chain's state machines (additive, no override)
            var stateMachineViews = effectiveStateMachinesAdmin(item, itemById, stateMachinesByItem, statesByStateMachine, transitionsByFromState);

            var binaryLinks = effectiveBinaryLinks(item, itemById, binaryLinksByEntity, traitIdsByItem, traitById);

            return new AdminItemDefinitionView(item.id(), item.name(), item.description(), traitRefs, allContents.properties(), allContents.groups(), allLinks,
                    binaryLinks,
                    contentResolver.sortableFieldsFor(allContents), contentResolver.projectableFieldsFor(allContents),
                    stateMachineViews.isEmpty() ? null : stateMachineViews,
                    item.supertypeId(), item.abstractType(), item.displayLabelPattern(), item.displayBinaryPerspectiveId());
        }).toList();

        var traitViews = traits.stream().map(trait -> {
            var contents = ownerContents.byTrait().getOrDefault(trait.id(), Contents.EMPTY);
            var links = buildPerspectiveAdminViews(trait.id(), perspectivesByEntity, entityNameMap, itemEntityIds, null);
            return new AdminTraitDefinitionView(trait.id(), trait.name(), trait.description(), contents.properties(), contents.groups(), links,
                    binaryLinksByEntity.getOrDefault(trait.id(), Map.of()),
                    contentResolver.sortableFieldsFor(contents), contentResolver.projectableFieldsFor(contents));
        }).toList();

        var linkViews = store.getAllLinkIds().stream()
                .map(id -> {
                    var contents = ownerContents.byLink().getOrDefault(id, Contents.EMPTY);
                    return new AdminLinkView(id, contents.properties(), contents.groups());
                })
                .toList();

        var binaryLinkViews = store.getAllBinaryLinkIds().stream()
                .map(id -> {
                    var contents = ownerContents.byBinaryLink().getOrDefault(id, Contents.EMPTY);
                    return new AdminBinaryLinkView(id, contents.properties(), contents.groups());
                })
                .toList();

        List<PropertyTypeView> propertyTypes = Arrays.stream(PropertyType.values())
                .map(type -> new PropertyTypeView(type, type.validCardinalities()))
                .toList();

        var controlledLists = buildControlledListViews(ownerContents, entityNameMap);

        var binaryViews = BinarySchemaAdminViews.of(binarySchema.schema());
        return new AdminSchemaView(itemViews, traitViews, linkViews, binaryLinkViews, propertyTypes, controlledLists, revisions.current(),
                binaryViews.types(), binaryViews.traits(), binaryViews.links());
    }

    // controlledListStore.getAllLists() + a valueCount per list + the reverse "which properties
    // point at each list" map, built from each owner's own (not inherited) contents, so each property
    // appears once, under its true owner. Link-owned list-backed properties are rare; they get a
    // generic owner label since links carry no name.
    private List<AdminControlledListView> buildControlledListViews(OwnerContents ownerContents, Map<UUID, String> entityNameMap) {
        Map<UUID, List<AdminControlledListView.UsageRef>> usageByListId = new HashMap<>();
        ownerContents.byItem().forEach((ownerId, contents) -> collectListUsage(contents,
                new ListOwner(entityNameMap.getOrDefault(ownerId, "(item)"), ownerId, PropertyContainerKind.ITEM), usageByListId));
        ownerContents.byTrait().forEach((ownerId, contents) -> collectListUsage(contents,
                new ListOwner(entityNameMap.getOrDefault(ownerId, "(trait)"), ownerId, PropertyContainerKind.TRAIT), usageByListId));
        ownerContents.byLink().forEach((ownerId, contents) -> collectListUsage(contents,
                new ListOwner("(link property)", ownerId, PropertyContainerKind.ITEM_LINK), usageByListId));

        return controlledListStore.getAllLists().stream()
                .map(list -> new AdminControlledListView(list.id(), list.name(), list.valueType(),
                        controlledListStore.countValues(list.id()),
                        usageByListId.getOrDefault(list.id(), List.of())))
                .toList();
    }

    private record ListOwner(String label, UUID id, PropertyContainerKind kind) {}

    private void collectListUsage(Contents contents, ListOwner owner, Map<UUID, List<AdminControlledListView.UsageRef>> out) {
        collectListUsage(contents.properties(), contents.groups(), owner, out);
    }

    private void collectListUsage(List<AdminPropertyDefinitionView> props, List<AdminPropertyGroupView> groups, ListOwner owner,
                                  Map<UUID, List<AdminControlledListView.UsageRef>> out) {
        for (AdminPropertyDefinitionView p : props) {
            if (p.controlledListId() != null) {
                out.computeIfAbsent(p.controlledListId(), k -> new ArrayList<>())
                        .add(new AdminControlledListView.UsageRef(p.id(), p.name(), owner.label(), owner.id(), owner.kind()));
            }
        }
        for (AdminPropertyGroupView g : groups) {
            collectListUsage(g.properties(), g.groups(), owner, out);
        }
    }

    // Each item type's or trait's own binary link perspectives, by name (definedIn unset).
    private Map<UUID, Map<String, AdminBinaryLinkPerspectiveView>> binaryLinkViewsByEntity() {
        BinarySchema schema = binarySchema.schema();
        Map<UUID, Map<String, AdminBinaryLinkPerspectiveView>> byEntity = new HashMap<>();
        store.getBinaryLinkPerspectivesByEntity().forEach((entityId, perspectives) -> perspectives.forEach(p ->
                byEntity.computeIfAbsent(entityId, k -> new LinkedHashMap<>()).put(p.name(), new AdminBinaryLinkPerspectiveView(
                        p.id(), p.linkId(), p.acceptsId() == null ? null : schema.entityName(p.acceptsId()).orElse(p.acceptsId().toString()), p.description(),
                        p.minCardinality(), p.maxCardinality(), null))));
        return byEntity;
    }

    // An item type's binary links: its own, its traits' (tagged with the trait), then its supertype chain's (its own tagged
    // with the supertype they come from), as its item links are.
    private Map<String, AdminBinaryLinkPerspectiveView> effectiveBinaryLinks(
            ItemRecord item, Map<UUID, ItemRecord> itemById, Map<UUID, Map<String, AdminBinaryLinkPerspectiveView>> byEntity,
            Map<UUID, List<UUID>> traitIdsByItem, Map<UUID, TraitRecord> traitById) {
        var result = new LinkedHashMap<>(byEntity.getOrDefault(item.id(), Map.of()));
        for (UUID traitId : traitIdsByItem.getOrDefault(item.id(), List.of())) {
            var fromTrait = new DefinedInView(SchemaContentResolver.ENTITY_KIND_TRAIT, traitById.get(traitId).name());
            byEntity.getOrDefault(traitId, Map.of()).forEach((name, p) -> result.put(name, definedIn(p, fromTrait)));
        }
        var supertype = item.supertypeId() == null ? null : itemById.get(item.supertypeId());
        if (supertype != null) {
            var fromSupertype = new DefinedInView(SchemaContentResolver.ENTITY_KIND_SUPERTYPE, supertype.name());
            effectiveBinaryLinks(supertype, itemById, byEntity, traitIdsByItem, traitById)
                    .forEach((name, p) -> result.put(name, p.definedIn() == null ? definedIn(p, fromSupertype) : p));
        }
        return result;
    }

    private static AdminBinaryLinkPerspectiveView definedIn(AdminBinaryLinkPerspectiveView p, DefinedInView definedIn) {
        return new AdminBinaryLinkPerspectiveView(p.id(), p.linkId(), p.accepts(), p.description(), p.minCardinality(), p.maxCardinality(),
                definedIn);
    }

    private Map<String, List<AdminItemLinkPerspectiveView>> ownAndTraitLinksAdmin(
            ItemRecord item, Map<UUID, List<SchemaStore.PerspectiveRecord>> perspectivesByEntity,
            Map<UUID, String> entityNameMap, Set<UUID> itemEntityIds,
            Map<UUID, List<UUID>> traitIdsByItem, Map<UUID, TraitRecord> traitById) {
        var traitIds = traitIdsByItem.getOrDefault(item.id(), List.of());
        var ownLinks = buildPerspectiveAdminViews(item.id(), perspectivesByEntity, entityNameMap, itemEntityIds, null);
        var traitLinks = traitIds.stream()
                .map(traitId -> {
                    var trait = traitById.get(traitId);
                    var definedIn = new DefinedInView(SchemaContentResolver.ENTITY_KIND_TRAIT, trait.name());
                    return buildPerspectiveAdminViews(trait.id(), perspectivesByEntity, entityNameMap, itemEntityIds, definedIn);
                })
                .filter(m -> m != null && !m.isEmpty())
                .reduce(new LinkedHashMap<>(), (acc, m) -> { acc.putAll(m); return acc; });
        return mergeLinkAdminMaps(ownLinks, traitLinks);
    }

    // Recursive counterpart to SchemaContentResolver.effectiveContents for links. mergeLinkAdminMaps
    // requires its second argument to be a non-null (possibly empty) map -- retagLinksAdminAsSupertype
    // upholds that even when the recursive call itself returns null (an ancestor with no links
    // of its own at all).
    private Map<String, List<AdminItemLinkPerspectiveView>> effectiveLinksAdmin(
            ItemRecord item, Map<UUID, ItemRecord> itemById,
            Map<UUID, List<SchemaStore.PerspectiveRecord>> perspectivesByEntity,
            Map<UUID, String> entityNameMap, Set<UUID> itemEntityIds,
            Map<UUID, List<UUID>> traitIdsByItem, Map<UUID, TraitRecord> traitById) {
        var own = ownAndTraitLinksAdmin(item, perspectivesByEntity, entityNameMap, itemEntityIds, traitIdsByItem, traitById);
        var supertype = item.supertypeId() == null ? null : itemById.get(item.supertypeId());
        if (supertype == null) return own;
        var inherited = effectiveLinksAdmin(supertype, itemById, perspectivesByEntity, entityNameMap, itemEntityIds, traitIdsByItem, traitById);
        return mergeLinkAdminMaps(own, retagLinksAdminAsSupertype(inherited, supertype.name()));
    }

    private Map<String, List<AdminItemLinkPerspectiveView>> retagLinksAdminAsSupertype(
            Map<String, List<AdminItemLinkPerspectiveView>> links, String supertypeName) {
        if (links == null) return new LinkedHashMap<>();
        var definedIn = new DefinedInView(SchemaContentResolver.ENTITY_KIND_SUPERTYPE, supertypeName);
        var result = new LinkedHashMap<String, List<AdminItemLinkPerspectiveView>>();
        links.forEach((name, list) -> result.put(name, list.stream()
                .map(p -> p.definedIn() == null
                        ? new AdminItemLinkPerspectiveView(p.id(), p.linkId(), p.targets(), p.description(), p.minCardinality(), p.maxCardinality(), definedIn,
                                p.symmetric(), p.minimumOnCreate(), p.maximumGoingForward())
                        : p)
                .toList()));
        return result;
    }

    private List<AdminStateMachineView> ownStateMachinesAdmin(
            ItemRecord item, Map<UUID, List<StateMachineRecord>> stateMachinesByItem,
            Map<UUID, List<StateRecord>> statesByStateMachine,
            Map<UUID, List<SchemaStore.TransitionRecord>> transitionsByFromState) {
        var rawStateMachines = stateMachinesByItem.get(item.id());
        if (rawStateMachines == null || rawStateMachines.isEmpty()) return List.of();
        return rawStateMachines.stream().map(machine -> {
            var rawStates = statesByStateMachine.getOrDefault(machine.id(), List.of());
            Map<UUID, String> stateNameById = rawStates.stream()
                    .collect(Collectors.toMap(StateRecord::id, StateRecord::name));
            var stateViews = rawStates.stream().map(state -> {
                var transitions = transitionsByFromState.getOrDefault(state.id(), List.of()).stream()
                        .map(t -> new AdminTransitionView(
                                t.id(), t.toStateId(), stateNameById.get(t.toStateId()),
                                t.name(), t.description(), t.processId(),
                                store.parseGuardCondition(t.guardCondition())))
                        .toList();
                return new AdminStateView(state.id(), state.name(), state.description(),
                        state.kind(), state.entryProcessId(), state.exitProcessId(), transitions);
            }).toList();
            return new AdminStateMachineView(machine.id(), machine.name(), machine.description(), stateViews,
                    store.parseLayout(machine.layout()));
        }).toList();
    }

    // Additive, no override: a subtype's effective state machines are its own plus every
    // ancestor's, concatenated. Unlike properties/links, AdminStateMachineView carries no
    // definedIn -- a state machine either belongs to this type or an ancestor's, and since it's
    // never redefined along the way (strictly additive), there's nothing to disambiguate.
    private List<AdminStateMachineView> effectiveStateMachinesAdmin(
            ItemRecord item, Map<UUID, ItemRecord> itemById,
            Map<UUID, List<StateMachineRecord>> stateMachinesByItem,
            Map<UUID, List<StateRecord>> statesByStateMachine,
            Map<UUID, List<SchemaStore.TransitionRecord>> transitionsByFromState) {
        var own = ownStateMachinesAdmin(item, stateMachinesByItem, statesByStateMachine, transitionsByFromState);
        var supertype = item.supertypeId() == null ? null : itemById.get(item.supertypeId());
        if (supertype == null) return own;
        var inherited = effectiveStateMachinesAdmin(supertype, itemById, stateMachinesByItem, statesByStateMachine, transitionsByFromState);
        return Stream.concat(own.stream(), inherited.stream()).toList();
    }

    private Map<String, List<AdminItemLinkPerspectiveView>> buildPerspectiveAdminViews(
            UUID entityId,
            Map<UUID, List<SchemaStore.PerspectiveRecord>> perspectivesByEntity,
            Map<UUID, String> entityNameMap,
            Set<UUID> itemEntityIds,
            DefinedInView definedIn) {
        var perspectives = perspectivesByEntity.get(entityId);
        if (perspectives == null || perspectives.isEmpty()) return null;
        return perspectives.stream().map(p -> {
            var inverses = store.findInversePerspectives(p.linkId(), p.id());
            // No other perspective: a symmetric link, whose far end is this same entity.
            boolean symmetric = inverses.isEmpty();
            var targets = (symmetric ? List.of(p) : inverses).stream()
                    .map(inv -> new TargetEntityView(entityNameMap.get(inv.entityId()),
                            itemEntityIds.contains(inv.entityId()) ? "item" : SchemaContentResolver.ENTITY_KIND_TRAIT))
                    .toList();
            return Map.entry(p.name(), new AdminItemLinkPerspectiveView(
                    p.id(), p.linkId(), targets, p.description(), p.minCardinality(), p.maxCardinality(), definedIn, symmetric,
                    p.minimumOnCreate(), p.maximumGoingForward()));
        }).collect(Collectors.groupingBy(Map.Entry::getKey, LinkedHashMap::new, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    private Map<String, List<AdminItemLinkPerspectiveView>> mergeLinkAdminMaps(
            Map<String, List<AdminItemLinkPerspectiveView>> own,
            Map<String, List<AdminItemLinkPerspectiveView>> inherited) {
        if (own == null && inherited.isEmpty()) return null;
        var result = new LinkedHashMap<String, List<AdminItemLinkPerspectiveView>>();
        if (own != null) result.putAll(own);
        result.putAll(inherited);
        return result.isEmpty() ? null : result;
    }
}
