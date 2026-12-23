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

// states is keyed by state machine name (resolved from the register's id-keyed storage at
// assembly time -- see RegisterStore's own comments on this), a sibling of properties,
// not folded into it: state-machine info is a distinct concept from an item's own properties. Null
// (not an empty map) for the common case of an item type with no state machines at all.
//
// displayLabel is always populated (never null in practice) -- computed at assembly time from the
// item type's effective display-label pattern (ItemProjectionEngine.computeDisplayLabel), or
// the item's own id if no pattern is configured or evaluation failed. Every UI consumer should use
// this directly rather than guessing a label from properties.
//
// categories: an admin gets every category on the item; a non-admin gets only the categories they
// hold an item:read grant on (the existence of categories they can't read is never disclosed). Since a
// non-admin only sees an item at all because one of its categories is granted, this list is
// non-empty in practice for them. Currently only populated on the top-level projected item, not on
// any item reached through a link's own nested ProjectedItem -- a real follow-up, not an oversight
// (the store now returns every linked item's category ids, so it's an assembly change).
//
// createdDate/createdBy read straight off the register row -- that row already carries the
// authoritative values (set at staging/commit time by LedgerRegisterCoordinatorImpl, see
// RegisterStore.insertItemRow's own comment), so this is never a ledger read at
// projection time. createdDate/createdBy never change after the item's first commit, no matter
// how many updates follow.
//
// updatedDate/updatedBy are @Nullable and genuinely null for an item that's only ever been
// created -- there is no "updated" until a real update happens, not an updated equal to the
// item's own creation. Once the item has been updated at least once, they reflect the most
// recent update's actor/time, same as createdDate/createdBy do for creation.
//
// createdBy/updatedBy are UserInfo, resolved from the register row's own raw
// createdByUserId/updatedByUserId -- RegisterStore populates only the *UserId fields
// (register must never import the security partition, directly or via an injected resolver: it
// has no way to produce a real UserInfo), leaving createdBy/updatedBy null; ItemReadService
// (which already legitimately crosses partition boundaries) resolves them afterward, batched
// across the whole page, before anything reaches a controller. createdByUserId/updatedByUserId
// are @JsonIgnore -- an implementation seam for that enrichment step, never part of the actual
// wire response. updatedBy is additionally null whenever updatedByUserId itself is null.
//
// binaries: the binaries the item holds, by binary link (docs/ntrloc-binary-space-plan.md §5.3), as the caller may read
// them; top-level items only for now. Absent where not worked out (a proxy).
//
// displayBinary: the binary the item holds through its type's display binary link, where the caller may read that link
// (DisplayBinaries). Absent otherwise.
//
// proxy: only on an item that's a proxy for one held in another domain (peering), saying whether it was looked up
// there; see ProjectedProxy and ProxyProjection.
//
// conformance and edit: only on a single-item projection's top-level item (docs/ntrloc-schema-evolution-plan.md decisions
// 11, 40; collections say nothing of revisions), and absent from the JSON otherwise. A single-item read says what may be
// edited in edit, so it carries no permissions.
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
