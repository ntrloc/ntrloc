/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * The schema as admins see it. The binary types, traits and binary–binary links are the binary schema, read only,
 * shaped as items, traits and links are. Built once per schema change, with its lookups by id and name.
 */
@JsonPropertyOrder({"items", "traits", "links", "binaryLinks", "propertyTypes", "controlledLists", "schemaRevision", "binaryTypes",
        "binaryTraits", "binaryBinaryLinks"})
public final class AdminSchemaView {

    private final List<AdminItemDefinitionView> items;
    private final List<AdminTraitDefinitionView> traits;
    private final List<AdminLinkView> links;
    private final List<AdminBinaryLinkView> binaryLinks;
    private final List<PropertyTypeView> propertyTypes;
    private final List<AdminControlledListView> controlledLists;
    private final long schemaRevision;
    private final List<AdminBinaryTypeView> binaryTypes;
    private final List<AdminBinaryTraitView> binaryTraits;
    private final List<AdminBinaryBinaryLinkView> binaryBinaryLinks;

    private final Map<UUID, AdminItemDefinitionView> itemsById;
    private final Map<String, AdminItemDefinitionView> itemsByName;
    private final Map<UUID, AdminTraitDefinitionView> traitsById;
    private final Map<String, AdminTraitDefinitionView> traitsByName;
    private final Map<UUID, AdminLinkView> linksById;
    private final Map<UUID, AdminBinaryLinkView> binaryLinksById;
    private final Map<UUID, AdminBinaryTypeView> binaryTypesById;
    private final Map<UUID, AdminBinaryBinaryLinkView> binaryBinaryLinksById;
    private final Map<UUID, AdminPropertyDefinitionView> allProperties;
    private final Map<UUID, AdminItemLinkPerspectiveView> allPerspectives;

    /**
     * Creates the view and its lookups.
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
    public AdminSchemaView(List<AdminItemDefinitionView> items, List<AdminTraitDefinitionView> traits, List<AdminLinkView> links,
                           List<AdminBinaryLinkView> binaryLinks, List<PropertyTypeView> propertyTypes,
                           List<AdminControlledListView> controlledLists, long schemaRevision, List<AdminBinaryTypeView> binaryTypes,
                           List<AdminBinaryTraitView> binaryTraits, List<AdminBinaryBinaryLinkView> binaryBinaryLinks) {
        this.items = items;
        this.traits = traits;
        this.links = links;
        this.binaryLinks = binaryLinks;
        this.propertyTypes = propertyTypes;
        this.controlledLists = controlledLists;
        this.schemaRevision = schemaRevision;
        this.binaryTypes = binaryTypes;
        this.binaryTraits = binaryTraits;
        this.binaryBinaryLinks = binaryBinaryLinks;
        this.itemsById = index(items, AdminItemDefinitionView::id);
        this.itemsByName = index(items, AdminItemDefinitionView::name);
        this.traitsById = index(traits, AdminTraitDefinitionView::id);
        this.traitsByName = index(traits, AdminTraitDefinitionView::name);
        this.linksById = index(links, AdminLinkView::id);
        this.binaryLinksById = index(binaryLinks, AdminBinaryLinkView::id);
        this.binaryTypesById = index(binaryTypes, AdminBinaryTypeView::id);
        this.binaryBinaryLinksById = index(binaryBinaryLinks, AdminBinaryBinaryLinkView::id);
        this.allProperties = Collections.unmodifiableMap(collectProperties());
        this.allPerspectives = Collections.unmodifiableMap(collectPerspectives());
    }

    /**
     * The item types.
     *
     * @return the item types
     */
    @JsonProperty("items")
    public List<AdminItemDefinitionView> items() {
        return items;
    }

    /**
     * The traits.
     *
     * @return the traits
     */
    @JsonProperty("traits")
    public List<AdminTraitDefinitionView> traits() {
        return traits;
    }

    /**
     * The item link types.
     *
     * @return the item link types
     */
    @JsonProperty("links")
    public List<AdminLinkView> links() {
        return links;
    }

    /**
     * The item–binary link types.
     *
     * @return the item–binary link types
     */
    @JsonProperty("binaryLinks")
    public List<AdminBinaryLinkView> binaryLinks() {
        return binaryLinks;
    }

    /**
     * The property types, with their valid cardinalities.
     *
     * @return the property types, with their valid cardinalities
     */
    @JsonProperty("propertyTypes")
    public List<PropertyTypeView> propertyTypes() {
        return propertyTypes;
    }

    /**
     * The controlled lists.
     *
     * @return the controlled lists
     */
    @JsonProperty("controlledLists")
    public List<AdminControlledListView> controlledLists() {
        return controlledLists;
    }

    /**
     * The schema revision this is the schema at.
     *
     * @return the schema revision this is the schema at
     */
    @JsonProperty("schemaRevision")
    public long schemaRevision() {
        return schemaRevision;
    }

    /**
     * The binary types.
     *
     * @return the binary types
     */
    @JsonProperty("binaryTypes")
    public List<AdminBinaryTypeView> binaryTypes() {
        return binaryTypes;
    }

    /**
     * The binary traits.
     *
     * @return the binary traits
     */
    @JsonProperty("binaryTraits")
    public List<AdminBinaryTraitView> binaryTraits() {
        return binaryTraits;
    }

    /**
     * The binary–binary link types.
     *
     * @return the binary–binary link types
     */
    @JsonProperty("binaryBinaryLinks")
    public List<AdminBinaryBinaryLinkView> binaryBinaryLinks() {
        return binaryBinaryLinks;
    }

    /**
     * An item type by id.
     *
     * @param id the item type's id
     * @return the item type, or empty
     */
    public Optional<AdminItemDefinitionView> getItem(UUID id) {
        return Optional.ofNullable(itemsById.get(id));
    }

    /**
     * An item type by name.
     *
     * @param name the item type's name
     * @return the item type, or empty
     */
    public Optional<AdminItemDefinitionView> getItem(String name) {
        return Optional.ofNullable(itemsByName.get(name));
    }

    /**
     * A trait by id.
     *
     * @param id the trait's id
     * @return the trait, or empty
     */
    public Optional<AdminTraitDefinitionView> getTrait(UUID id) {
        return Optional.ofNullable(traitsById.get(id));
    }

    /**
     * A trait by name.
     *
     * @param name the trait's name
     * @return the trait, or empty
     */
    public Optional<AdminTraitDefinitionView> getTrait(String name) {
        return Optional.ofNullable(traitsByName.get(name));
    }

    /**
     * An item link type by id.
     *
     * @param id the link type's id
     * @return the link type, or empty
     */
    public Optional<AdminLinkView> getLink(UUID id) {
        return Optional.ofNullable(linksById.get(id));
    }

    /**
     * An item–binary link type by id.
     *
     * @param id the binary link type's id
     * @return the binary link type, or empty
     */
    public Optional<AdminBinaryLinkView> getBinaryLink(UUID id) {
        return Optional.ofNullable(binaryLinksById.get(id));
    }

    /**
     * A binary type by id.
     *
     * @param id the binary type's id
     * @return the binary type, or empty
     */
    public Optional<AdminBinaryTypeView> getBinaryType(UUID id) {
        return Optional.ofNullable(binaryTypesById.get(id));
    }

    /**
     * A binary–binary link type by id.
     *
     * @param id the link type's id
     * @return the link type, or empty
     */
    public Optional<AdminBinaryBinaryLinkView> getBinaryBinaryLink(UUID id) {
        return Optional.ofNullable(binaryBinaryLinksById.get(id));
    }

    /**
     * Every property of every item type, trait, item link and binary link, groups included, by id.
     *
     * @return the properties, by id
     */
    public Map<UUID, AdminPropertyDefinitionView> allProperties() {
        return allProperties;
    }

    /**
     * Every perspective of every item type and trait, by id (one declared on a trait or supertype is the same on each type).
     *
     * @return the perspectives, by id
     */
    public Map<UUID, AdminItemLinkPerspectiveView> allPerspectives() {
        return allPerspectives;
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

    private Map<UUID, AdminPropertyDefinitionView> collectProperties() {
        Map<UUID, AdminPropertyDefinitionView> all = new HashMap<>();
        items.forEach(i -> collect(i.properties(), i.groups(), all));
        traits.forEach(t -> collect(t.properties(), t.groups(), all));
        links.forEach(l -> collect(l.properties(), l.groups(), all));
        binaryLinks.forEach(l -> collect(l.properties(), l.groups(), all));
        return all;
    }

    private Map<UUID, AdminItemLinkPerspectiveView> collectPerspectives() {
        Map<UUID, AdminItemLinkPerspectiveView> all = new HashMap<>();
        items.forEach(i -> { if (i.links() != null) i.links().values().forEach(list -> list.forEach(p -> all.putIfAbsent(p.id(), p))); });
        traits.forEach(t -> { if (t.links() != null) t.links().values().forEach(list -> list.forEach(p -> all.putIfAbsent(p.id(), p))); });
        return all;
    }

    private static void collect(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups,
                                Map<UUID, AdminPropertyDefinitionView> into) {
        properties.forEach(p -> into.put(p.id(), p));
        groups.forEach(g -> collect(g.properties(), g.groups(), into));
    }

    /** The first of any with the same key, as a linear search finding the first would. */
    private static <K, V> Map<K, V> index(List<V> values, Function<V, K> key) {
        Map<K, V> index = new HashMap<>();
        values.forEach(v -> index.putIfAbsent(key.apply(v), v));
        return Collections.unmodifiableMap(index);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AdminSchemaView that && schemaRevision == that.schemaRevision && items.equals(that.items)
                && traits.equals(that.traits) && links.equals(that.links) && binaryLinks.equals(that.binaryLinks)
                && propertyTypes.equals(that.propertyTypes) && controlledLists.equals(that.controlledLists)
                && binaryTypes.equals(that.binaryTypes) && binaryTraits.equals(that.binaryTraits)
                && binaryBinaryLinks.equals(that.binaryBinaryLinks);
    }

    @Override
    public int hashCode() {
        return Objects.hash(items, traits, links, binaryLinks, propertyTypes, controlledLists, schemaRevision, binaryTypes, binaryTraits,
                binaryBinaryLinks);
    }

    @Override
    public String toString() {
        return "AdminSchemaView[schemaRevision=" + schemaRevision + ", items=" + items.size() + ", traits=" + traits.size()
                + ", links=" + links.size() + "]";
    }
}
