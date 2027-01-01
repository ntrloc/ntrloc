/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.lang.Nullable;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * An item as projected for its caller.
 *
 * @param itemId the item
 * @param itemType its type, by name
 * @param properties its values, by property name
 * @param links its links followed, by name
 * @param states its standing in each state machine, by name; null for a type with none
 * @param permissions what the caller may do with it
 * @param displayLabel from the type's effective pattern, or the item's id; never null
 * @param categories all of them for an admin, otherwise those the caller holds item:read on; top-level items only
 * @param createdDate when it was created
 * @param createdByUserId who created it, for resolving; not in the JSON
 * @param createdBy who created it, resolved
 * @param updatedDate when it was last updated; null until it's updated
 * @param updatedByUserId who last updated it, for resolving; not in the JSON
 * @param updatedBy who last updated it, resolved
 * @param conformance where it stands; on a single-item projection's top-level item only
 * @param edit what may be edited; on a single-item projection's top-level item only
 * @param proxy on a proxy only: whether it was looked up (ProxyProjection)
 * @param displayBinary what it holds through its type's display binary link, if the caller may read that
 * @param binaries what it holds, by binary link, as the caller may read them; top-level items only
 * @param aggregates what was worked out about it, by the names the projection gave (AggregateSpec); asked-for only
 */
public record ProjectedItem(UUID itemId, String itemType, Map<String, Object> properties, Map<String, List<ProjectedLink>> links, @Nullable Map<String, ProjectedItemState> states, @Nullable ProjectedItemPermissions permissions, String displayLabel, @Nullable List<String> categories,
                             OffsetDateTime createdDate, @JsonIgnore UUID createdByUserId, @Nullable UserInfo createdBy,
                             @Nullable OffsetDateTime updatedDate, @JsonIgnore @Nullable UUID updatedByUserId, @Nullable UserInfo updatedBy,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable ProjectedConformance conformance,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable ItemEdit edit,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable ProjectedProxy proxy,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable DisplayBinary displayBinary,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Map<String, List<ProjectedItemBinaryLink>> binaries,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Map<String, Object> aggregates) {

    /**
     * An item holding no binaries.
     *
     * @param itemId the item
     * @param itemType its type, by name
     * @param properties its values, by property name
     * @param links its links followed, by name
     * @param states its standing in each state machine, by name; null for a type with none
     * @param permissions what the caller may do with it
     * @param displayLabel from the type's effective pattern, or the item's id; never null
     * @param categories all of them for an admin, otherwise those the caller holds item:read on; top-level items only
     * @param createdDate when it was created
     * @param createdByUserId who created it, for resolving; not in the JSON
     * @param createdBy who created it, resolved
     * @param updatedDate when it was last updated; null until it's updated
     * @param updatedByUserId who last updated it, for resolving; not in the JSON
     * @param updatedBy who last updated it, resolved
     * @param conformance where it stands; on a single-item projection's top-level item only
     * @param edit what may be edited; on a single-item projection's top-level item only
     * @param proxy on a proxy only: whether it was looked up (ProxyProjection)
     * @param displayBinary what it holds through its type's display binary link, if the caller may read that
     */
    public ProjectedItem(UUID itemId, String itemType, Map<String, Object> properties, Map<String, List<ProjectedLink>> links,
                         @Nullable Map<String, ProjectedItemState> states, @Nullable ProjectedItemPermissions permissions, String displayLabel,
                         @Nullable List<String> categories, OffsetDateTime createdDate, UUID createdByUserId, @Nullable UserInfo createdBy,
                         @Nullable OffsetDateTime updatedDate, @Nullable UUID updatedByUserId, @Nullable UserInfo updatedBy,
                         @Nullable ProjectedConformance conformance, @Nullable ItemEdit edit, @Nullable ProjectedProxy proxy,
                         @Nullable DisplayBinary displayBinary) {
        this(itemId, itemType, properties, links, states, permissions, displayLabel, categories, createdDate, createdByUserId, createdBy,
                updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, displayBinary, null);
    }

    /**
     * An item with no conformance, edit, proxy, display binary or binaries.
     *
     * @param itemId the item
     * @param itemType its type, by name
     * @param properties its values, by property name
     * @param links its links followed, by name
     * @param states its standing in each state machine, by name; null for a type with none
     * @param permissions what the caller may do with it
     * @param displayLabel from the type's effective pattern, or the item's id; never null
     * @param categories all of them for an admin, otherwise those the caller holds item:read on; top-level items only
     * @param createdDate when it was created
     * @param createdByUserId who created it, for resolving; not in the JSON
     * @param createdBy who created it, resolved
     * @param updatedDate when it was last updated; null until it's updated
     * @param updatedByUserId who last updated it, for resolving; not in the JSON
     * @param updatedBy who last updated it, resolved
     */
    public ProjectedItem(UUID itemId, String itemType, Map<String, Object> properties, Map<String, List<ProjectedLink>> links,
                         @Nullable Map<String, ProjectedItemState> states, @Nullable ProjectedItemPermissions permissions, String displayLabel,
                         @Nullable List<String> categories, OffsetDateTime createdDate, UUID createdByUserId, @Nullable UserInfo createdBy,
                         @Nullable OffsetDateTime updatedDate, @Nullable UUID updatedByUserId, @Nullable UserInfo updatedBy) {
        this(itemId, itemType, properties, links, states, permissions, displayLabel, categories, createdDate, createdByUserId, createdBy,
                updatedDate, updatedByUserId, updatedBy, null, null, null, null);
    }

    /**
     * An item with no aggregates.
     *
     * @param itemId the item
     * @param itemType its type, by name
     * @param properties its values, by property name
     * @param links its links followed, by name
     * @param states its standing in each state machine, by name; null for a type with none
     * @param permissions what the caller may do with it
     * @param displayLabel from the type's effective pattern, or the item's id; never null
     * @param categories all of them for an admin, otherwise those the caller holds item:read on; top-level items only
     * @param createdDate when it was created
     * @param createdByUserId who created it, for resolving; not in the JSON
     * @param createdBy who created it, resolved
     * @param updatedDate when it was last updated; null until it's updated
     * @param updatedByUserId who last updated it, for resolving; not in the JSON
     * @param updatedBy who last updated it, resolved
     * @param conformance where it stands; on a single-item projection's top-level item only
     * @param edit what may be edited; on a single-item projection's top-level item only
     * @param proxy on a proxy only: whether it was looked up (ProxyProjection)
     * @param displayBinary what it holds through its type's display binary link, if the caller may read that
     * @param binaries what it holds, by binary link, as the caller may read them; top-level items only
     */
    public ProjectedItem(UUID itemId, String itemType, Map<String, Object> properties, Map<String, List<ProjectedLink>> links,
                         @Nullable Map<String, ProjectedItemState> states, @Nullable ProjectedItemPermissions permissions, String displayLabel,
                         @Nullable List<String> categories, OffsetDateTime createdDate, UUID createdByUserId, @Nullable UserInfo createdBy,
                         @Nullable OffsetDateTime updatedDate, @Nullable UUID updatedByUserId, @Nullable UserInfo updatedBy,
                         @Nullable ProjectedConformance conformance, @Nullable ItemEdit edit, @Nullable ProjectedProxy proxy,
                         @Nullable DisplayBinary displayBinary, @Nullable Map<String, List<ProjectedItemBinaryLink>> binaries) {
        this(itemId, itemType, properties, links, states, permissions, displayLabel, categories, createdDate, createdByUserId, createdBy,
                updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, displayBinary, binaries, null);
    }

    /**
     * With its links as given.
     *
     * @param newLinks the links
     * @return the item
     */
    public ProjectedItem withLinks(Map<String, List<ProjectedLink>> newLinks) {
        return new ProjectedItem(itemId, itemType, properties, newLinks, states, permissions, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, displayBinary, binaries, aggregates);
    }

    /**
     * As a single-item read returns it: with its links as given, where it stands, and what may be edited; no permissions.
     *
     * @param newLinks the links
     * @param newConformance where it stands
     * @param newEdit what may be edited
     * @return the item
     */
    public ProjectedItem forEditing(Map<String, List<ProjectedLink>> newLinks, @Nullable ProjectedConformance newConformance, ItemEdit newEdit) {
        return new ProjectedItem(itemId, itemType, properties, newLinks, states, null, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, newConformance, newEdit, proxy, displayBinary, binaries, aggregates);
    }

    /**
     * Without permissions, here or on its links' items (a linked item in a single-item read).
     *
     * @return the item
     */
    public ProjectedItem withoutPermissions() {
        Map<String, List<ProjectedLink>> stripped = new java.util.LinkedHashMap<>();
        links.forEach((name, list) -> stripped.put(name, list.stream().map(ProjectedLink::withoutPermissions).toList()));
        return new ProjectedItem(itemId, itemType, properties, stripped, states, null, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, displayBinary, binaries, aggregates);
    }

    /**
     * As a proxy projects once looked up (or not): with the source's values, label and links as given.
     *
     * @param newProperties the source's values
     * @param newDisplayLabel the source's label
     * @param newLinks the links
     * @param newProxy whether it was looked up
     * @return the item
     */
    public ProjectedItem asProxy(Map<String, Object> newProperties, String newDisplayLabel, Map<String, List<ProjectedLink>> newLinks,
                                 ProjectedProxy newProxy) {
        return new ProjectedItem(itemId, itemType, newProperties, newLinks, states, permissions, newDisplayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, newProxy, displayBinary, binaries, aggregates);
    }

    /**
     * With these properties instead.
     *
     * @param newProperties the properties
     * @return the item
     */
    public ProjectedItem withProperties(Map<String, Object> newProperties) {
        return new ProjectedItem(itemId, itemType, newProperties, links, states, permissions, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, displayBinary, binaries, aggregates);
    }

    /**
     * With its display binary (see DisplayBinaries) and its links as given.
     *
     * @param newDisplayBinary the display binary
     * @param newLinks the links
     * @return the item
     */
    public ProjectedItem withDisplayBinary(@Nullable DisplayBinary newDisplayBinary, Map<String, List<ProjectedLink>> newLinks) {
        return new ProjectedItem(itemId, itemType, properties, newLinks, states, permissions, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, newDisplayBinary, binaries, aggregates);
    }

    /**
     * With the binaries it holds, by binary link (ItemBinaries).
     *
     * @param newBinaries the binaries
     * @return the item
     */
    public ProjectedItem withBinaries(Map<String, List<ProjectedItemBinaryLink>> newBinaries) {
        return new ProjectedItem(itemId, itemType, properties, links, states, permissions, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, displayBinary, newBinaries, aggregates);
    }

    /**
     * With what was worked out about it (the projection's aggregates).
     *
     * @param newAggregates the values, by aggregate name
     * @return the item
     */
    public ProjectedItem withAggregates(Map<String, Object> newAggregates) {
        return new ProjectedItem(itemId, itemType, properties, links, states, permissions, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, displayBinary, binaries, newAggregates);
    }
}
