/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import org.ntrloc.graph.configuration.schema.view.SortableFieldView;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AdminTraitDefinitionView(UUID id, String name, String description, List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups, Map<String, List<AdminItemLinkPerspectiveView>> links, Map<String, AdminBinaryLinkPerspectiveView> binaryLinks, List<SortableFieldView> sortableFields, List<String> projectableFields) {
}
