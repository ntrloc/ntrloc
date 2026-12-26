/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;

import java.util.List;
import java.util.UUID;

/**
 * A controlled list, as the schema editor shows it. Its values aren't here: a list can be large, and the editor loads
 * them when it needs them.
 *
 * @param id the list
 * @param name its name
 * @param valueType its values' type
 * @param valueCount how many values it has
 * @param usedBy every property using it
 */
public record AdminControlledListView(UUID id, String name, PropertyType valueType, int valueCount,
                                      List<UsageRef> usedBy) {
    /**
     * A property using the list.
     *
     * @param propertyId the property
     * @param propertyName its name
     * @param ownerLabel what owns it, as shown
     * @param ownerId what owns it
     * @param ownerKind what kind of thing owns it
     */
    public record UsageRef(UUID propertyId, String propertyName, String ownerLabel, UUID ownerId, PropertyContainerKind ownerKind) {}
}
