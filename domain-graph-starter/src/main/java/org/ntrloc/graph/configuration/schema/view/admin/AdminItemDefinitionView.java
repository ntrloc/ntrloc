/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import org.ntrloc.graph.configuration.schema.view.SortableFieldView;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * An item type, as the schema editor shows it: its own properties, groups and links, and those it has from its traits
 * and supertypes.
 *
 * @param id the item type
 * @param name its name
 * @param description its description
 * @param traits its traits
 * @param properties its properties
 * @param groups its property groups
 * @param links its link perspectives, by name
 * @param binaryLinks its binary links, by name
 * @param sortableFields what its items can be sorted on
 * @param projectableFields what can be projected of its items
 * @param stateMachines its state machines
 * @param supertypeId its supertype
 * @param abstractType whether it's abstract
 * @param displayLabelPattern its display label pattern
 * @param displayBinaryPerspectiveId its display binary link
 */
public record AdminItemDefinitionView(UUID id, String name, String description, List<TraitRefView> traits, List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups, Map<String, List<AdminItemLinkPerspectiveView>> links, Map<String, AdminBinaryLinkPerspectiveView> binaryLinks, List<SortableFieldView> sortableFields, List<String> projectableFields, @Nullable List<AdminStateMachineView> stateMachines, @Nullable UUID supertypeId, boolean abstractType, @Nullable String displayLabelPattern, @Nullable UUID displayBinaryPerspectiveId) {
}
