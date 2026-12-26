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

/**
 * A link as projected: its properties, the item it reaches, and the caller's permissions on the link itself (null
 * unless asked for). Its created and updated fields are the link's own, as ProjectedItem's are. conformance: on a
 * single-item projection's own links, when behind their link type's latest revision.
 */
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
