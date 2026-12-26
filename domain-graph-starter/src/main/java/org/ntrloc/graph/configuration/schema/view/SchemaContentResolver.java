/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view;

import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.configuration.schema.type.SchemaStore;
import org.ntrloc.graph.configuration.schema.type.SchemaStore.ItemRecord;
import org.ntrloc.graph.configuration.schema.type.SchemaStore.TraitRecord;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/** How a container's own and inherited properties and groups resolve from SchemaStore's rows, for both schema views. */
@Component
class SchemaContentResolver {

    static final String ENTITY_KIND_TRAIT = "trait";
    static final String ENTITY_KIND_SUPERTYPE = "supertype";

    private static final List<SortableFieldView> SYSTEM_SORTABLE_FIELDS = List.of(
            new SortableFieldView("itemId",          true),
            new SortableFieldView("itemType",        true),
            new SortableFieldView("createdDate",     true),
            new SortableFieldView("createdBy",       true),
            new SortableFieldView("updatedDate",     true),
            new SortableFieldView("updatedBy",       true),
            new SortableFieldView("visibilityState", true)
    );

    private final SchemaStore store;

    SchemaContentResolver(SchemaStore store) {
        this.store = store;
    }

    List<SortableFieldView> sortableFieldsFor(Contents contents) {
        var result = new ArrayList<>(SYSTEM_SORTABLE_FIELDS);
        appendSortableFields(contents.properties(), contents.groups(), "", result);
        return List.copyOf(result);
    }

    /**
     * Every scalar leaf, by dot-path, a trait's under its name. Groups and multi-valued properties can't be sorted by.
     */
    private void appendSortableFields(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups,
                                      String pathPrefix, List<SortableFieldView> result) {
        for (var p : properties) {
            if (p.cardinality() == PropertyCardinality.SINGLE) result.add(new SortableFieldView(pathPrefix + p.name(), false));
        }
        for (var g : groups) {
            appendSortableFields(g.properties(), g.groups(), pathPrefix + g.name() + ".", result);
        }
    }

    List<String> projectableFieldsFor(Contents contents) {
        List<String> result = new ArrayList<>();
        appendProjectableFields(contents.properties(), contents.groups(), "", result);
        return List.copyOf(result);
    }

    /**
     * Every leaf that can be selected for return, by dot-path, multi-valued ones included; system fields aren't
     * properties.
     */
    private void appendProjectableFields(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups,
                                          String pathPrefix, List<String> result) {
        for (var p : properties) {
            result.add(pathPrefix + p.name());
        }
        for (var g : groups) {
            appendProjectableFields(g.properties(), g.groups(), pathPrefix + g.name() + ".", result);
        }
    }

    /**
     * What a container (item type, trait, link type or group) directly holds: its properties and its property groups,
     * the latter already resolved recursively.
     */
    record Contents(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
        static final Contents EMPTY = new Contents(List.of(), List.of());
    }

    /**
     * Every owner's own (not inherited) contents. Properties and groups are read from separate tables, each already
     * keyed by its single parent, so this is just stitching them together.
     */
    record OwnerContents(Map<UUID, Contents> byItem, Map<UUID, Contents> byTrait, Map<UUID, Contents> byLink,
                         Map<UUID, Contents> byBinaryLink) {}

    OwnerContents loadOwnerContents() {
        var propertiesByGroup = store.getPropertiesByGroup();
        var groupsByGroup = store.getGroupsByGroup();
        return new OwnerContents(
                resolveContents(store.getPropertiesByItem(), store.getGroupsByItem(), propertiesByGroup, groupsByGroup),
                resolveContents(store.getPropertiesByTrait(), store.getGroupsByTrait(), propertiesByGroup, groupsByGroup),
                resolveContents(store.getPropertiesByLink(), store.getGroupsByLink(), propertiesByGroup, groupsByGroup),
                resolveContents(store.getPropertiesByBinaryLink(), store.getGroupsByBinaryLink(), propertiesByGroup, groupsByGroup));
    }

    private Map<UUID, Contents> resolveContents(
            Map<UUID, List<AdminPropertyDefinitionView>> propertiesByOwner, Map<UUID, List<SchemaStore.GroupRecord>> groupsByOwner,
            Map<UUID, List<AdminPropertyDefinitionView>> propertiesByGroup, Map<UUID, List<SchemaStore.GroupRecord>> groupsByGroup) {
        Set<UUID> owners = new HashSet<>(propertiesByOwner.keySet());
        owners.addAll(groupsByOwner.keySet());
        Map<UUID, Contents> result = new HashMap<>();
        for (UUID owner : owners) {
            result.put(owner, new Contents(
                    propertiesByOwner.getOrDefault(owner, List.of()),
                    groupsByOwner.getOrDefault(owner, List.of()).stream()
                            .map(g -> resolveGroup(g, propertiesByGroup, groupsByGroup))
                            .toList()));
        }
        return result;
    }

    private AdminPropertyGroupView resolveGroup(
            SchemaStore.GroupRecord group,
            Map<UUID, List<AdminPropertyDefinitionView>> propertiesByGroup, Map<UUID, List<SchemaStore.GroupRecord>> groupsByGroup) {
        return new AdminPropertyGroupView(group.id(), group.name(), group.description(), null,
                propertiesByGroup.getOrDefault(group.id(), List.of()),
                groupsByGroup.getOrDefault(group.id(), List.of()).stream()
                        .map(child -> resolveGroup(child, propertiesByGroup, groupsByGroup))
                        .toList());
    }

    /** An item type's own contents and its traits', side by side, each tagged with the trait it came from. */
    Contents ownAndTraitContents(
            ItemRecord item, Map<UUID, List<UUID>> traitIdsByItem, OwnerContents ownerContents, Map<UUID, TraitRecord> traitById) {
        var own = ownerContents.byItem().getOrDefault(item.id(), Contents.EMPTY);
        List<AdminPropertyDefinitionView> properties = new ArrayList<>(own.properties());
        List<AdminPropertyGroupView> groups = new ArrayList<>(own.groups());
        for (UUID traitId : traitIdsByItem.getOrDefault(item.id(), List.of())) {
            var tag = new DefinedInView(ENTITY_KIND_TRAIT, traitById.get(traitId).name());
            var contents = ownerContents.byTrait().getOrDefault(traitId, Contents.EMPTY);
            contents.properties().forEach(p -> properties.add(p.withDefinedIn(tag)));
            contents.groups().forEach(g -> groups.add(g.withDefinedIn(tag)));
        }
        return new Contents(List.copyOf(properties), List.copyOf(groups));
    }

    /**
     * Own and trait contents, and the supertype chain's, each tagged with where it was first defined; a trait met twice
     * counts once.
     */
    Contents effectiveContents(
            ItemRecord item, Map<UUID, ItemRecord> itemById, Map<UUID, List<UUID>> traitIdsByItem,
            OwnerContents ownerContents, Map<UUID, TraitRecord> traitById) {
        var own = ownAndTraitContents(item, traitIdsByItem, ownerContents, traitById);
        var supertype = item.supertypeId() == null ? null : itemById.get(item.supertypeId());
        if (supertype == null) return own;
        var superContents = effectiveContents(supertype, itemById, traitIdsByItem, ownerContents, traitById);
        var tag = new DefinedInView(ENTITY_KIND_SUPERTYPE, supertype.name());
        Set<UUID> present = new HashSet<>();
        own.properties().forEach(p -> present.add(p.id()));
        own.groups().forEach(g -> present.add(g.id()));
        var inheritedProps = superContents.properties().stream()
                .filter(p -> !present.contains(p.id()))
                .map(p -> p.definedIn() == null ? p.withDefinedIn(tag) : p)
                .toList();
        var inheritedGroups = superContents.groups().stream()
                .filter(g -> !present.contains(g.id()))
                .map(g -> g.definedIn() == null ? g.withDefinedIn(tag) : g)
                .toList();
        return new Contents(
                Stream.concat(own.properties().stream(), inheritedProps.stream()).toList(),
                Stream.concat(own.groups().stream(), inheritedGroups.stream()).toList());
    }
}
