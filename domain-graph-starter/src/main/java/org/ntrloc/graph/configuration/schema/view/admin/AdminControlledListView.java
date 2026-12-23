/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;

import java.util.List;
import java.util.UUID;

// A reusable controlled list as a first-class schema element. Values are NOT inlined here (a list
// can be large and buildAdminSchema runs on every save); the editor lazy-loads them from
// GET /api/admin/schema/controlled-lists/{id}. usedBy is every property currently pointing at it,
// with the item type, trait or link that owns it (ownerId, ownerKind) so an editor can link there.
public record AdminControlledListView(UUID id, String name, PropertyType valueType, int valueCount,
                                      List<UsageRef> usedBy) {
    public record UsageRef(UUID propertyId, String propertyName, String ownerLabel, UUID ownerId, PropertyContainerKind ownerKind) {}
}
