/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.ntrloc.graph.configuration.schema.list.ControlledListValues;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.history.SchemaRestoreStore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Shared validation helpers for the per-family mutation appliers (ItemMutationApplier, TraitMutationApplier, etc.) --
 * split out alongside them so each applier stays focused on its own mutation family without duplicating these checks.
 */
public final class SchemaMutationValidation {

    private static final String THIS_ITEM_TYPE = "this item type";
    private static final String SUPERTYPE = "supertype";

    private SchemaMutationValidation() {
    }

    // --- Names ---
    //
    // A property or group's name is unique among its siblings, checked here since they're in separate tables. An item
    // type's top level shares one namespace with its traits and its whole supertype chain, both ways, so composition
    // never shows in a path; its perspectives form another. A trait's top level is checked against every item type
    // implementing it.

    /**
     * Names supplied together in one create payload (an item/trait/link's initial contents, or a new group's) --
     * properties and groups share the one namespace, so callers pass both kinds through the same set.
     */
    static void requireUniqueName(Set<String> namesSeenSoFar, String name, String context) {
        if (!namesSeenSoFar.add(name)) {
            throw new IllegalArgumentException("'" + name + "' is defined more than once for " + context);
        }
    }

    // One name in a namespace, with what it belongs to: the item type or trait declaring a property
    // or group, or the perspective itself. The same name twice is a collision only between different
    // owners -- a trait reached at two levels of a supertype chain is one owner. Two perspectives of one
    // link are two owners: a link both sides call the same is a symmetric link, with one perspective.
    private record OwnedName(String name, UUID owner) {}

    /** One of the two namespaces an item type has, as declared by an item type or by a trait. */
    private record Namespace(String noun, Function<UUID, List<OwnedName>> declaredByItem,
                             Function<UUID, List<OwnedName>> declaredByTrait) {}

    private static Namespace propertyNames(SchemaStore store) {
        return new Namespace("a property or group",
                itemId -> owned(store.findChildNames(new SchemaStore.PropertyOwnerRef(PropertyContainerKind.ITEM, itemId)), itemId),
                traitId -> owned(store.findChildNames(new SchemaStore.PropertyOwnerRef(PropertyContainerKind.TRAIT, traitId)), traitId));
    }

    private static Namespace perspectiveNames(SchemaStore store) {
        Map<UUID, List<SchemaStore.PerspectiveRecord>> byEntity = store.getPerspectivesByEntity();
        Function<UUID, List<OwnedName>> declared = entityId -> byEntity.getOrDefault(entityId, List.of()).stream()
                .map(p -> new OwnedName(p.name(), p.id()))
                .toList();
        return new Namespace("a link perspective", declared, declared);
    }

    /** Item–binary link perspectives are a namespace of their own, apart from properties and item link perspectives. */
    private static Namespace binaryLinkPerspectiveNames(SchemaStore store) {
        Map<UUID, List<SchemaStore.BinaryLinkPerspectiveRecord>> byEntity = store.getBinaryLinkPerspectivesByEntity();
        Function<UUID, List<OwnedName>> declared = entityId -> byEntity.getOrDefault(entityId, List.of()).stream()
                .map(p -> new OwnedName(p.name(), p.id()))
                .toList();
        return new Namespace("a binary link perspective", declared, declared);
    }

    private static List<Namespace> namespaces(SchemaStore store) {
        return List.of(propertyNames(store), perspectiveNames(store), binaryLinkPerspectiveNames(store));
    }

    private static List<OwnedName> owned(Set<String> names, UUID owner) {
        return names.stream().map(name -> new OwnedName(name, owner)).toList();
    }

    /**
     * What one item type puts into a namespace at its own level: what it declares, and what each trait it implements
     * directly declares.
     */
    private static List<OwnedName> levelOf(Namespace namespace, Map<UUID, List<UUID>> traitIdsByItem, UUID itemId) {
        List<OwnedName> names = new ArrayList<>(namespace.declaredByItem().apply(itemId));
        for (UUID traitId : traitIdsByItem.getOrDefault(itemId, List.of())) {
            names.addAll(namespace.declaredByTrait().apply(traitId));
        }
        return names;
    }

    private static void requireNoCollision(List<OwnedName> added, List<OwnedName> existing, Namespace namespace, String where) {
        for (OwnedName a : added) {
            for (OwnedName e : existing) {
                if (a.name().equals(e.name()) && !a.owner().equals(e.owner())) {
                    throw new IllegalArgumentException("'" + a.name() + "' is already " + namespace.noun() + " on " + where);
                }
            }
        }
    }

    /**
     * {@code added} joining item type itemId's namespace: checked against its own level and every level of its supertype
     * chain in both directions.
     */
    private static void requireAvailableAcrossChain(SchemaStore store, Namespace namespace, UUID itemId, List<OwnedName> added) {
        Map<UUID, UUID> supertypeById = supertypeById(store);
        Map<UUID, List<UUID>> traitIdsByItem = store.getTraitIdsByItem();
        requireNoCollision(added, levelOf(namespace, traitIdsByItem, itemId), namespace, named("item type", store, itemId));
        for (UUID ancestor : ancestorsOf(supertypeById, itemId)) {
            requireNoCollision(added, levelOf(namespace, traitIdsByItem, ancestor), namespace, named(SUPERTYPE, store, ancestor));
        }
        for (UUID descendant : descendantsOf(supertypeById, itemId)) {
            requireNoCollision(added, levelOf(namespace, traitIdsByItem, descendant), namespace, named("subtype", store, descendant));
        }
    }

    private static List<UUID> implementersOf(SchemaStore store, UUID traitId) {
        return store.getTraitIdsByItem().entrySet().stream()
                .filter(entry -> entry.getValue().contains(traitId))
                .map(Map.Entry::getKey)
                .toList();
    }

    private static Map<UUID, UUID> supertypeById(SchemaStore store) {
        // Collectors.toMap throws on a null value, so items with no supertype (the common case) are
        // filtered out rather than mapped to null -- an absent key and a null-mapped key behave
        // identically for these walks.
        return store.getAllItems().stream()
                .filter(item -> item.supertypeId() != null)
                .collect(Collectors.toMap(SchemaStore.ItemRecord::id, SchemaStore.ItemRecord::supertypeId));
    }

    private static List<UUID> ancestorsOf(Map<UUID, UUID> supertypeById, UUID itemId) {
        List<UUID> ancestors = new ArrayList<>();
        UUID current = supertypeById.get(itemId);
        while (current != null) {
            ancestors.add(current);
            current = supertypeById.get(current);
        }
        return ancestors;
    }

    private static Set<UUID> descendantsOf(Map<UUID, UUID> supertypeById, UUID itemId) {
        Map<UUID, List<UUID>> childrenBySupertype = new HashMap<>();
        supertypeById.forEach((child, parent) -> childrenBySupertype.computeIfAbsent(parent, k -> new ArrayList<>()).add(child));
        Set<UUID> descendants = new LinkedHashSet<>();
        List<UUID> frontier = new ArrayList<>(childrenBySupertype.getOrDefault(itemId, List.of()));
        while (!frontier.isEmpty()) {
            UUID next = frontier.remove(frontier.size() - 1);
            if (descendants.add(next)) {
                frontier.addAll(childrenBySupertype.getOrDefault(next, List.of()));
            }
        }
        return descendants;
    }

    /** e.g. "supertype 'Vehicle'", for naming where a collision is. */
    private static String named(String role, SchemaStore store, UUID itemId) {
        return role + " '" + itemName(store, itemId) + "'";
    }

    private static String itemName(SchemaStore store, UUID itemId) {
        return store.getAllItems().stream()
                .filter(i -> i.id().equals(itemId))
                .findFirst()
                .map(SchemaStore.ItemRecord::name)
                .orElse(itemId.toString());
    }

    static void requireKnownParent(SchemaStore store, SchemaStore.PropertyOwnerRef parent) {
        boolean known = switch (parent.kind()) {
            case ITEM -> store.getAllItems().stream().anyMatch(i -> i.id().equals(parent.ownerId()));
            case TRAIT -> store.getAllTraits().stream().anyMatch(t -> t.id().equals(parent.ownerId()));
            case ITEM_LINK -> store.getAllLinkIds().contains(parent.ownerId());
            case BINARY_LINK -> store.getAllBinaryLinkIds().contains(parent.ownerId());
            case GROUP -> store.findGroup(parent.ownerId()).isPresent();
        };
        if (!known) {
            throw new IllegalArgumentException("Unknown " + parent.kind().name().toLowerCase() + ": " + parent.ownerId());
        }
    }

    /**
     * A new property or group named {@code name} under {@code parent} (also used for a rename, and a move's target). At an item
     * type's or a trait's top level, it joins every implementing item type's namespace as well.
     */
    static void requireNameAvailable(SchemaStore store, SchemaStore.PropertyOwnerRef parent, String name, String context) {
        if (store.findChildNames(parent).contains(name)) {
            throw new IllegalArgumentException("'" + name + "' already exists on " + context);
        }
        Namespace namespace = propertyNames(store);
        List<OwnedName> added = List.of(new OwnedName(name, parent.ownerId()));
        switch (parent.kind()) {
            case ITEM -> requireAvailableAcrossChain(store, namespace, parent.ownerId(), added);
            case TRAIT -> implementersOf(store, parent.ownerId())
                    .forEach(itemId -> requireAvailableAcrossChain(store, namespace, itemId, added));
            default -> { /* only siblings share a group's or a link's namespace */ }
        }
    }

    /**
     * Implementing a trait puts its properties, groups and perspectives of both kinds into the item type's namespaces,
     * so none of their names can already be taken there or anywhere in its supertype chain in either direction.
     */
    static void requireTraitMembersAvailable(SchemaStore store, UUID itemId, UUID traitId) {
        for (Namespace namespace : namespaces(store)) {
            requireAvailableAcrossChain(store, namespace, itemId, namespace.declaredByTrait().apply(traitId));
        }
    }

    // A brand-new item type's whole initial namespaces -- the property/group names it declares and
    // everything the traits it implements bring -- checked among themselves, then against everything
    // its supertype chain already owns. Inheritance is strictly additive -- no override, ever -- so a
    // name already owned anywhere up the chain can't be re-declared lower down.
    static void requireNamesAvailableForNewItemType(SchemaStore store, UUID supertypeId, Set<String> ownNames, List<UUID> traitIds) {
        requireNewLevelAvailable(store, propertyNames(store), owned(ownNames, new UUID(0, 0)), traitIds, supertypeId);
        requireNewLevelAvailable(store, perspectiveNames(store), List.of(), traitIds, supertypeId);
        requireNewLevelAvailable(store, binaryLinkPerspectiveNames(store), List.of(), traitIds, supertypeId);
    }

    private static void requireNewLevelAvailable(SchemaStore store, Namespace namespace, List<OwnedName> own,
                                                 List<UUID> traitIds, UUID supertypeId) {
        List<OwnedName> level = new ArrayList<>(own);
        for (UUID traitId : traitIds) {
            List<OwnedName> traitNames = namespace.declaredByTrait().apply(traitId);
            requireNoCollision(traitNames, level, namespace, THIS_ITEM_TYPE);
            level.addAll(traitNames);
        }
        if (supertypeId == null) return;
        Map<UUID, List<UUID>> traitIdsByItem = store.getTraitIdsByItem();
        for (UUID ancestor : chainFrom(supertypeById(store), supertypeId)) {
            requireNoCollision(level, levelOf(namespace, traitIdsByItem, ancestor), namespace, named(SUPERTYPE, store, ancestor));
        }
    }

    /**
     * Re-parenting: the item type's own namespaces, plus every descendant's (they all inherit the new ancestors too),
     * against the proposed supertype's whole chain.
     */
    static void requireNoTopLevelCollisionsForSupertype(SchemaStore store, UUID itemId, UUID proposedSupertypeId) {
        Map<UUID, UUID> supertypeById = supertypeById(store);
        Map<UUID, List<UUID>> traitIdsByItem = store.getTraitIdsByItem();
        List<UUID> moving = new ArrayList<>();
        moving.add(itemId);
        moving.addAll(descendantsOf(supertypeById, itemId));
        for (Namespace namespace : namespaces(store)) {
            for (UUID member : moving) {
                List<OwnedName> names = levelOf(namespace, traitIdsByItem, member);
                for (UUID ancestor : chainFrom(supertypeById, proposedSupertypeId)) {
                    requireNoCollision(names, levelOf(namespace, traitIdsByItem, ancestor), namespace,
                            named(SUPERTYPE, store, ancestor));
                }
            }
        }
    }

    /**
     * A perspective name is free on an item type, or on a trait and every item type implementing it. owner: the
     * perspective being renamed, or anything that isn't one, such as a new link's id.
     */
    static void requirePerspectiveNameAvailable(SchemaStore store, UUID entityId, String name, UUID owner) {
        requireNameAvailableIn(store, perspectiveNames(store), entityId, name, owner);
    }

    /** The same for the item end of an item–binary link, in that namespace. */
    static void requireBinaryLinkPerspectiveNameAvailable(SchemaStore store, UUID entityId, String name, UUID owner) {
        requireNameAvailableIn(store, binaryLinkPerspectiveNames(store), entityId, name, owner);
    }

    private static void requireNameAvailableIn(SchemaStore store, Namespace namespace, UUID entityId, String name, UUID owner) {
        List<OwnedName> added = List.of(new OwnedName(name, owner));
        boolean isItemType = store.getAllItems().stream().anyMatch(item -> item.id().equals(entityId));
        if (isItemType) {
            requireAvailableAcrossChain(store, namespace, entityId, added);
            return;
        }
        requireNoCollision(added, namespace.declaredByTrait().apply(entityId), namespace, "this trait");
        implementersOf(store, entityId).forEach(itemId -> requireAvailableAcrossChain(store, namespace, itemId, added));
    }

    /**
     * The whole live schema's names, after a restore brought back names that may have been taken since.
     *
     * @param store the schema store
     * @param restores the removed elements
     */
    public static void requireNoNameCollisions(SchemaStore store, SchemaRestoreStore restores) {
        restores.duplicateSiblingNames().stream().findFirst().ifPresent(d -> {
            throw new IllegalArgumentException("'" + d.name() + "' would be used twice on '" + d.where() + "'; restore it under another name");
        });
        Map<UUID, UUID> supertypeById = supertypeById(store);
        Map<UUID, List<UUID>> traitIdsByItem = store.getTraitIdsByItem();
        for (Namespace namespace : namespaces(store)) {
            for (SchemaStore.ItemRecord item : store.getAllItems()) {
                Map<String, Set<UUID>> owners = new HashMap<>();
                for (UUID level : chainFrom(supertypeById, item.id())) {
                    levelOf(namespace, traitIdsByItem, level).forEach(n -> owners.computeIfAbsent(n.name(), k -> new HashSet<>()).add(n.owner()));
                }
                owners.forEach((name, by) -> {
                    if (by.size() > 1) {
                        throw new IllegalArgumentException("'" + name + "' would be " + namespace.noun() + " twice on item type '"
                                + item.name() + "'; restore it under another name");
                    }
                });
            }
        }
    }

    /**
     * startId and every supertype above it. The item types that have what's declared on entityId (an item type or
     * trait): it and its subtypes, or the trait's implementers and their subtypes.
     */
    static Set<UUID> itemTypesHaving(SchemaStore store, UUID entityId) {
        Map<UUID, UUID> supertypeById = supertypeById(store);
        Set<UUID> declaring = new HashSet<>(implementersOf(store, entityId));
        if (store.getAllItems().stream().anyMatch(i -> i.id().equals(entityId))) declaring.add(entityId);
        Set<UUID> having = new HashSet<>(declaring);
        declaring.forEach(id -> having.addAll(descendantsOf(supertypeById, id)));
        return having;
    }

    private static List<UUID> chainFrom(Map<UUID, UUID> supertypeById, UUID startId) {
        List<UUID> chain = new ArrayList<>();
        chain.add(startId);
        chain.addAll(ancestorsOf(supertypeById, startId));
        return chain;
    }

    /** An item type or a trait: a perspective can be on either, and nothing else in the database checks the id. */
    static void requireKnownItemOrTrait(SchemaStore store, UUID id) {
        boolean known = store.getAllItems().stream().anyMatch(item -> item.id().equals(id))
                || store.getAllTraits().stream().anyMatch(trait -> trait.id().equals(id));
        if (!known) {
            throw new IllegalArgumentException("Unknown item or trait: " + id);
        }
    }

    /**
     * Data is never removed by deleting its schema, even with a warning: a trait in use can't be deleted until it's
     * unassigned.
     */
    static void requireTraitNotInUse(SchemaStore store, UUID traitId) {
        if (store.isTraitInUse(traitId)) {
            String name = store.getAllTraits().stream()
                    .filter(t -> t.id().equals(traitId))
                    .findFirst()
                    .map(SchemaStore.TraitRecord::name)
                    .orElse(traitId.toString());
            throw new IllegalArgumentException(
                    "Cannot delete trait '" + name + "' because it is still implemented by an item type");
        }
    }

    static void requireItemTypeNotInUse(SchemaStore store, UUID itemTypeId) {
        if (store.isItemTypeInUse(itemTypeId)) {
            String name = store.getAllItems().stream()
                    .filter(i -> i.id().equals(itemTypeId))
                    .findFirst()
                    .map(SchemaStore.ItemRecord::name)
                    .orElse(itemTypeId.toString());
            throw new IllegalArgumentException(
                    "Cannot delete item type '" + name + "' because items of this type still exist");
        }
    }

    /** A subtype's shape includes everything it inherits, so its parent can't go out from under it. */
    static void requireNoSubtypes(SchemaStore store, UUID itemTypeId) {
        var items = store.getAllItems();
        List<String> subtypes = items.stream()
                .filter(i -> itemTypeId.equals(i.supertypeId()))
                .map(SchemaStore.ItemRecord::name)
                .sorted()
                .toList();
        if (!subtypes.isEmpty()) {
            String name = items.stream().filter(i -> i.id().equals(itemTypeId)).findFirst()
                    .map(SchemaStore.ItemRecord::name).orElse(itemTypeId.toString());
            throw new IllegalArgumentException("Cannot delete item type '" + name + "' because "
                    + String.join(", ", subtypes) + (subtypes.size() == 1 ? " inherits" : " inherit") + " from it");
        }
    }

    /** An item type's name is free among item types (a trait's among traits); self: the one being renamed, or null. */
    static void requireItemTypeNameAvailable(SchemaStore store, String name, UUID self) {
        if (store.getAllItems().stream().anyMatch(i -> i.name().equals(name) && !i.id().equals(self))) {
            throw new IllegalArgumentException("There's already an item type named " + name + ".");
        }
    }

    static void requireTraitNameAvailable(SchemaStore store, String name, UUID self) {
        if (store.getAllTraits().stream().anyMatch(t -> t.name().equals(name) && !t.id().equals(self))) {
            throw new IllegalArgumentException("There's already a trait named " + name + ".");
        }
    }

    static void requireKnownItem(SchemaStore store, UUID id) {
        boolean known = store.getAllItems().stream().anyMatch(item -> item.id().equals(id));
        if (!known) {
            throw new IllegalArgumentException("Unknown item type: " + id);
        }
    }

    /**
     * Item types form a single-parent tree, not a DAG -- walk proposedSupertypeId's own ancestor chain and reject if
     * itemId would appear in it (including the trivial one-node cycle where proposedSupertypeId equals itemId itself,
     * an item can't be its own supertype).
     */
    static void requireNoSupertypeCycle(SchemaStore store, UUID itemId, UUID proposedSupertypeId) {
        // Collectors.toMap uses Map.merge internally and throws on a null value, so items with no supertype (the common
        // case) are filtered out rather than mapped to null -- an absent key and a key mapped to null behave
        // identically for this walk (get() returns null either way).
        Map<UUID, UUID> supertypeById = store.getAllItems().stream()
                .filter(item -> item.supertypeId() != null)
                .collect(Collectors.toMap(SchemaStore.ItemRecord::id, SchemaStore.ItemRecord::supertypeId));
        UUID current = proposedSupertypeId;
        while (current != null) {
            if (current.equals(itemId)) {
                throw new IllegalArgumentException("Cannot set supertype: would create a cycle");
            }
            current = supertypeById.get(current);
        }
    }

    /**
     * Property groups nest in a single-parent tree, the same shape as the supertype chain above -- same cycle risk,
     * same walk. Only relevant when the *new* parent of a moved group is itself a group (nesting into an
     * item/trait/link can never cycle, and a property is always a leaf).
     */
    static void requireNoGroupContainmentCycle(SchemaStore store, UUID groupId, UUID proposedParentGroupId) {
        Map<UUID, UUID> parentByGroup = store.getParentGroupIdByGroup();
        UUID current = proposedParentGroupId;
        while (current != null) {
            if (current.equals(groupId)) {
                throw new IllegalArgumentException("Cannot move property group: would create a containment cycle");
            }
            current = parentByGroup.get(current);
        }
    }

    /** A group that still contains anything is never deleted, and never cascades into what it holds. */
    static void requireGroupEmpty(SchemaStore store, UUID groupId) {
        if (!store.isGroupEmpty(groupId)) {
            String name = store.findGroup(groupId).map(SchemaStore.GroupRecord::name).orElse(groupId.toString());
            throw new IllegalArgumentException("Cannot delete property group '" + name + "' because it is not empty");
        }
    }

    /**
     * Types that can be facetable: BOOLEAN, or one a controlled list can carry. The list itself may be attached later.
     */
    private static boolean facetableType(PropertyType type) {
        return type == PropertyType.BOOLEAN || ControlledListValues.SUPPORTED_TYPES.contains(type);
    }

    static void requireFacetableEligible(PropertyType type, PropertyCardinality cardinality, boolean facetable) {
        if (!facetable) return;
        if (cardinality != PropertyCardinality.SINGLE || !facetableType(type)) {
            throw new IllegalArgumentException(
                    "Only a SINGLE-cardinality property backed by a controlled list, or a BOOLEAN, can be marked facetable");
        }
    }

    // --- State machines ---
    // START/END are pseudostates: one of each per machine, born with the machine, undeletable, and
    // not creatable or renameable through the normal state mutations. The sentinel names below are
    // reserved so a NORMAL state can never collide with a pseudostate row.

    /**
     * Refuses the START and END pseudostates' names for a state.
     *
     * @param name the name
     */
    public static void requireNotReservedStateName(String name) {
        if (SchemaStore.START_STATE_NAME.equals(name) || SchemaStore.END_STATE_NAME.equals(name)) {
            throw new IllegalArgumentException("State name '" + name + "' is reserved for the START/END pseudostates");
        }
    }

    /**
     * Refuses to remove a START or END pseudostate.
     *
     * @param store the schema store
     * @param stateId the state
     */
    public static void requireDeletableState(SchemaStore store, UUID stateId) {
        SchemaStore.StateRecord state = store.findState(stateId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown state: " + stateId));
        if (!SchemaStore.STATE_KIND_NORMAL.equals(state.kind())) {
            throw new IllegalArgumentException("The START and END pseudostates cannot be deleted");
        }
    }

    /**
     * Structural rules for a transition between fromStateId and toStateId, with the given (already-serialized) guard:
     * one being created, or {@code moving} (an existing one's id) being moved there. Enforced here rather than the DB so the
     * message is useful.
     *
     * @param store the schema store
     * @param fromStateId the state it leaves
     * @param toStateId the state it enters
     * @param serializedGuard its guard, as JSON; may be null
     * @param moving the transition being moved; null for a new one
     */
    public static void requireValidTransitionEndpoints(SchemaStore store, UUID fromStateId, UUID toStateId, String serializedGuard,
                                                UUID moving) {
        SchemaStore.StateRecord from = store.findState(fromStateId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown from-state: " + fromStateId));
        SchemaStore.StateRecord to = store.findState(toStateId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown to-state: " + toStateId));
        if (!from.stateMachineId().equals(to.stateMachineId())) {
            throw new IllegalArgumentException("A transition's states must belong to the same state machine");
        }
        if (fromStateId.equals(toStateId)) {
            throw new IllegalArgumentException("A transition can't lead from a state back to itself");
        }
        List<SchemaStore.TransitionRecord> others = store.getTransitionsByFromState().getOrDefault(fromStateId, List.of()).stream()
                .filter(t -> !t.id().equals(moving))
                .toList();
        if (others.stream().anyMatch(t -> t.toStateId().equals(toStateId))) {
            throw new IllegalArgumentException("There's already a transition from '" + from.name() + "' to '" + to.name() + "'");
        }
        if (SchemaStore.STATE_KIND_END.equals(from.kind())) {
            throw new IllegalArgumentException("The END pseudostate cannot have outgoing transitions");
        }
        if (SchemaStore.STATE_KIND_START.equals(to.kind())) {
            throw new IllegalArgumentException("The START pseudostate cannot have incoming transitions");
        }
        if (SchemaStore.STATE_KIND_START.equals(from.kind())) {
            if (serializedGuard != null) {
                throw new IllegalArgumentException("The transition out of START cannot have a guard condition");
            }
            if (!others.isEmpty()) {
                throw new IllegalArgumentException("START already has an outgoing transition");
            }
        }
    }

    /**
     * A guard may not be added to the START -> first-state transition on update either.
     *
     * @param store the schema store
     * @param transitionId the transition
     * @param serializedGuard its guard, as JSON; may be null
     */
    public static void requireGuardAllowedOnTransition(SchemaStore store, UUID transitionId, String serializedGuard) {
        if (serializedGuard == null) return;
        SchemaStore.TransitionRecord transition = store.findTransition(transitionId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown transition: " + transitionId));
        boolean fromStart = store.findState(transition.fromStateId())
                .map(s -> SchemaStore.STATE_KIND_START.equals(s.kind()))
                .orElse(false);
        if (fromStart) {
            throw new IllegalArgumentException("The transition out of START cannot have a guard condition");
        }
    }
}
