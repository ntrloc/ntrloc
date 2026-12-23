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

public record AdminItemDefinitionView(UUID id, String name, String description, List<TraitRefView> traits, List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups, Map<String, List<AdminItemLinkPerspectiveView>> links, Map<String, AdminBinaryLinkPerspectiveView> binaryLinks, List<SortableFieldView> sortableFields, List<String> projectableFields, @Nullable List<AdminStateMachineView> stateMachines, @Nullable UUID supertypeId, boolean abstractType, @Nullable String displayLabelPattern, @Nullable UUID displayBinaryPerspectiveId) {
}
