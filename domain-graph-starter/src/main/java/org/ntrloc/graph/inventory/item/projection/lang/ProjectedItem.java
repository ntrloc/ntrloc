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
 * <ul>
 * <li>states: by state machine name; null for a type with none.</li>
 * <li>displayLabel: from the type's effective pattern, or the item's id; never null.</li>
 * <li>categories: all of them for an admin, otherwise those the caller holds item:read on; top-level items only.</li>
 * <li>createdDate, createdBy: from the register row; never change. updatedDate, updatedBy: null until it's updated.</li>
 * <li>createdBy, updatedBy: filled in by ItemReadService from the *UserId fields, which aren't in the JSON.</li>
 * <li>binaries: what it holds, by binary link, as the caller may read them; top-level items only.</li>
 * <li>displayBinary: what it holds through its type's display binary link, if the caller may read that.</li>
 * <li>proxy: on a proxy only, saying whether it was looked up (ProxyProjection).</li>
 * <li>conformance, edit: on a single-item projection's top-level item only.</li>
 * </ul>
 */
public record ProjectedItem(UUID itemId, String itemType, Map<String, Object> properties, Map<String, List<ProjectedLink>> links, @Nullable Map<String, ProjectedItemState> states, @Nullable ProjectedItemPermissions permissions, String displayLabel, @Nullable List<String> categories,
                             OffsetDateTime createdDate, @JsonIgnore UUID createdByUserId, @Nullable UserInfo createdBy,
                             @Nullable OffsetDateTime updatedDate, @JsonIgnore @Nullable UUID updatedByUserId, @Nullable UserInfo updatedBy,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable ProjectedConformance conformance,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable ItemEdit edit,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable ProjectedProxy proxy,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable DisplayBinary displayBinary,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Map<String, List<ProjectedItemBinaryLink>> binaries) {

    public ProjectedItem(UUID itemId, String itemType, Map<String, Object> properties, Map<String, List<ProjectedLink>> links,
                         @Nullable Map<String, ProjectedItemState> states, @Nullable ProjectedItemPermissions permissions, String displayLabel,
                         @Nullable List<String> categories, OffsetDateTime createdDate, UUID createdByUserId, @Nullable UserInfo createdBy,
                         @Nullable OffsetDateTime updatedDate, @Nullable UUID updatedByUserId, @Nullable UserInfo updatedBy,
                         @Nullable ProjectedConformance conformance, @Nullable ItemEdit edit, @Nullable ProjectedProxy proxy,
                         @Nullable DisplayBinary displayBinary) {
        this(itemId, itemType, properties, links, states, permissions, displayLabel, categories, createdDate, createdByUserId, createdBy,
                updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, displayBinary, null);
    }

    public ProjectedItem(UUID itemId, String itemType, Map<String, Object> properties, Map<String, List<ProjectedLink>> links,
                         @Nullable Map<String, ProjectedItemState> states, @Nullable ProjectedItemPermissions permissions, String displayLabel,
                         @Nullable List<String> categories, OffsetDateTime createdDate, UUID createdByUserId, @Nullable UserInfo createdBy,
                         @Nullable OffsetDateTime updatedDate, @Nullable UUID updatedByUserId, @Nullable UserInfo updatedBy) {
        this(itemId, itemType, properties, links, states, permissions, displayLabel, categories, createdDate, createdByUserId, createdBy,
                updatedDate, updatedByUserId, updatedBy, null, null, null, null);
    }

    public ProjectedItem withLinks(Map<String, List<ProjectedLink>> newLinks) {
        return new ProjectedItem(itemId, itemType, properties, newLinks, states, permissions, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, displayBinary, binaries);
    }

    /** As a single-item read returns it: with its links as given, where it stands, and what may be edited; no permissions. */
    public ProjectedItem forEditing(Map<String, List<ProjectedLink>> newLinks, @Nullable ProjectedConformance newConformance, ItemEdit newEdit) {
        return new ProjectedItem(itemId, itemType, properties, newLinks, states, null, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, newConformance, newEdit, proxy, displayBinary, binaries);
    }

    /** Without permissions, here or on its links' items (a linked item in a single-item read). */
    public ProjectedItem withoutPermissions() {
        Map<String, List<ProjectedLink>> stripped = new java.util.LinkedHashMap<>();
        links.forEach((name, list) -> stripped.put(name, list.stream().map(ProjectedLink::withoutPermissions).toList()));
        return new ProjectedItem(itemId, itemType, properties, stripped, states, null, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, displayBinary, binaries);
    }

    /** As a proxy projects once looked up (or not): with the source's values, label and links as given. */
    public ProjectedItem asProxy(Map<String, Object> newProperties, String newDisplayLabel, Map<String, List<ProjectedLink>> newLinks,
                                 ProjectedProxy newProxy) {
        return new ProjectedItem(itemId, itemType, newProperties, newLinks, states, permissions, newDisplayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, newProxy, displayBinary, binaries);
    }

    /** With these properties instead. */
    public ProjectedItem withProperties(Map<String, Object> newProperties) {
        return new ProjectedItem(itemId, itemType, newProperties, links, states, permissions, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, displayBinary, binaries);
    }

    /** With its display binary (see DisplayBinaries) and its links as given. */
    public ProjectedItem withDisplayBinary(@Nullable DisplayBinary newDisplayBinary, Map<String, List<ProjectedLink>> newLinks) {
        return new ProjectedItem(itemId, itemType, properties, newLinks, states, permissions, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, newDisplayBinary, binaries);
    }

    /** With the binaries it holds, by binary link (ItemBinaries). */
    public ProjectedItem withBinaries(Map<String, List<ProjectedItemBinaryLink>> newBinaries) {
        return new ProjectedItem(itemId, itemType, properties, links, states, permissions, displayLabel, categories, createdDate,
                createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, conformance, edit, proxy, displayBinary, newBinaries);
    }
}
