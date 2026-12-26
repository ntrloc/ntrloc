/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import org.ntrloc.graph.configuration.schema.view.SortableFieldView;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A trait, as the schema editor shows it.
 *
 * @param id the trait
 * @param name its name
 * @param description its description
 * @param properties its properties
 * @param groups its property groups
 * @param links its link perspectives, by name
 * @param binaryLinks its binary links, by name
 * @param sortableFields what the items of types with it can be sorted on
 * @param projectableFields what can be projected of them
 */
public record AdminTraitDefinitionView(UUID id, String name, String description, List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups, Map<String, List<AdminItemLinkPerspectiveView>> links, Map<String, AdminBinaryLinkPerspectiveView> binaryLinks, List<SortableFieldView> sortableFields, List<String> projectableFields) {
}
