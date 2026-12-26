/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * schemaRevision: the schema revision this is the schema at. binaryTypes, binaryTraits, binaryBinaryLinks: the binary
 * schema, read only, shaped as items, traits and links are.
 *
 * @param items the item types
 * @param traits the traits
 * @param links the item link types
 * @param binaryLinks the item–binary link types
 * @param propertyTypes the property types, with their valid cardinalities
 * @param controlledLists the controlled lists
 * @param schemaRevision the schema revision this is the schema at
 * @param binaryTypes the binary types
 * @param binaryTraits the binary traits
 * @param binaryBinaryLinks the binary–binary link types
 */
public record AdminSchemaView(List<AdminItemDefinitionView> items, List<AdminTraitDefinitionView> traits,
                             List<AdminLinkView> links, List<AdminBinaryLinkView> binaryLinks, List<PropertyTypeView> propertyTypes,
                             List<AdminControlledListView> controlledLists, long schemaRevision, List<AdminBinaryTypeView> binaryTypes,
                             List<AdminBinaryTraitView> binaryTraits, List<AdminBinaryBinaryLinkView> binaryBinaryLinks) {

    /**
     * Every property of every item type, trait, item link and binary link, groups included, by id.
     *
     * @return the properties, by id
     */
    public Map<UUID, AdminPropertyDefinitionView> allProperties() {
        Map<UUID, AdminPropertyDefinitionView> all = new HashMap<>();
        items.forEach(i -> collect(i.properties(), i.groups(), all));
        traits.forEach(t -> collect(t.properties(), t.groups(), all));
        links.forEach(l -> collect(l.properties(), l.groups(), all));
        binaryLinks.forEach(l -> collect(l.properties(), l.groups(), all));
        return all;
    }

    /**
     * Every perspective of every item type and trait, by id (one declared on a trait or supertype is the same on each type).
     *
     * @return the perspectives, by id
     */
    public Map<UUID, AdminItemLinkPerspectiveView> allPerspectives() {
        Map<UUID, AdminItemLinkPerspectiveView> all = new HashMap<>();
        items.forEach(i -> { if (i.links() != null) i.links().values().forEach(list -> list.forEach(p -> all.putIfAbsent(p.id(), p))); });
        traits.forEach(t -> { if (t.links() != null) t.links().values().forEach(list -> list.forEach(p -> all.putIfAbsent(p.id(), p))); });
        return all;
    }

    /**
     * A link type's properties, groups included, by id.
     *
     * @param link the link type
     * @return the properties, by id
     */
    public static Map<UUID, AdminPropertyDefinitionView> properties(AdminLinkView link) {
        Map<UUID, AdminPropertyDefinitionView> all = new HashMap<>();
        collect(link.properties(), link.groups(), all);
        return all;
    }

    /**
     * A binary link type's properties, groups included, by id.
     *
     * @param link the binary link type
     * @return the properties, by id
     */
    public static Map<UUID, AdminPropertyDefinitionView> properties(AdminBinaryLinkView link) {
        Map<UUID, AdminPropertyDefinitionView> all = new HashMap<>();
        collect(link.properties(), link.groups(), all);
        return all;
    }

    /**
     * An item type's properties, groups included, by id.
     *
     * @param item the item type
     * @return the properties, by id
     */
    public static Map<UUID, AdminPropertyDefinitionView> properties(AdminItemDefinitionView item) {
        Map<UUID, AdminPropertyDefinitionView> all = new HashMap<>();
        collect(item.properties(), item.groups(), all);
        return all;
    }

    private static void collect(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups,
                                Map<UUID, AdminPropertyDefinitionView> into) {
        properties.forEach(p -> into.put(p.id(), p));
        groups.forEach(g -> collect(g.properties(), g.groups(), into));
    }
}
