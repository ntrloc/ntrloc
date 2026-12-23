/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.lang.Nullable;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

// permissions governs the link edge itself (link_property:write -> edit, link:delete -> delete)
// -- reuses ProjectedItemPermissions rather than a near-identical twin type since the shape (an
// edit tree plus a delete flag) is genuinely the same concept, just resolved from
// link_property:write/link:delete grants instead of property:write/item:delete ones. Null both
// when the caller's ProjectionSpec didn't ask for permissions at all (the common case -- see
// ProjectionSpec.includePermissions) and, within a leaf edit tree, wherever nothing is writable.
//
// createdDate/createdBy/updatedDate/updatedBy describe this LINK itself (same conventions as
// ProjectedItem's own fields, see its comment, including updatedDate/updatedByUserId/updatedBy
// being null until the link is actually updated) -- not the linked item's own provenance, which
// lives on item's own createdDate/createdBy/updatedDate/updatedBy instead. createdBy/updatedBy
// are UserInfo, resolved the same way and at the same point (ItemReadService) as ProjectedItem's
// own fields -- see that record's comment for why createdByUserId/updatedByUserId exist and are
// @JsonIgnore.
//
// conformance: only on a single-item projection's own links, and only when the link is behind its link type's latest
// revision (docs/ntrloc-schema-evolution-plan.md step 4.6, decision 11); left out of the JSON otherwise. behind is what
// it's made from, read with the link itself: the standing and the link's raw values by property id (never in the JSON,
// as createdByUserId isn't; it's resolved into conformance the same way, by ItemReadService).
public record ProjectedLink(UUID linkId, Map<String, Object> properties, ProjectedItem item, @Nullable ProjectedItemPermissions permissions,
                             OffsetDateTime createdDate, @JsonIgnore UUID createdByUserId, @Nullable UserInfo createdBy,
                             @Nullable OffsetDateTime updatedDate, @JsonIgnore @Nullable UUID updatedByUserId, @Nullable UserInfo updatedBy,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable ProjectedConformance conformance,
                             @JsonIgnore @Nullable Behind behind,
                             @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable ItemEdit.LinkEdit edit) {

    /** A link behind its link type's latest revision: its type, revision, the latest, and its values by property id. */
    public record Behind(UUID linkTypeId, int revision, int latest, Map<UUID, Object> values) {}

    public ProjectedLink(UUID linkId, Map<String, Object> properties, ProjectedItem item, @Nullable ProjectedItemPermissions permissions,
                         OffsetDateTime createdDate, UUID createdByUserId, @Nullable UserInfo createdBy,
                         @Nullable OffsetDateTime updatedDate, @Nullable UUID updatedByUserId, @Nullable UserInfo updatedBy) {
        this(linkId, properties, item, permissions, createdDate, createdByUserId, createdBy, updatedDate, updatedByUserId, updatedBy, null, null,
                null);
    }

    /** As a single-item read returns it: where it stands and what may be edited; no permissions, here or on its item. */
    public ProjectedLink forEditing(@Nullable ProjectedConformance newConformance, ItemEdit.LinkEdit newEdit) {
        return new ProjectedLink(linkId, properties, item.withoutPermissions(), null, createdDate, createdByUserId, createdBy, updatedDate,
                updatedByUserId, updatedBy, newConformance, behind, newEdit);
    }

    public ProjectedLink withItem(ProjectedItem newItem) {
        return new ProjectedLink(linkId, properties, newItem, permissions, createdDate, createdByUserId, createdBy, updatedDate,
                updatedByUserId, updatedBy, conformance, behind, edit);
    }

    ProjectedLink withoutPermissions() {
        return new ProjectedLink(linkId, properties, item.withoutPermissions(), null, createdDate, createdByUserId, createdBy, updatedDate,
                updatedByUserId, updatedBy, conformance, behind, edit);
    }
}
