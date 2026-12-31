/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.user;

import org.ntrloc.graph.configuration.schema.view.SortableFieldView;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * An item type the caller can read. {@code supertype} names its parent when they can read that too; {@code links} are
 * by the name this type gives each link; {@code sortableFields} are those of what they can read.
 *
 * @param name the item type
 * @param description its description
 * @param abstractType whether it's abstract
 * @param supertype its parent, when the caller can read that
 * @param properties what they can read
 * @param groups the groups of those
 * @param links the links they can read, by this type's name for each
 * @param binaryLinks the binary links they can read, by name
 * @param sortableFields what they can sort on
 */
public record ProjectionItemTypeView(String name, @Nullable String description, boolean abstractType, @Nullable String supertype,
                                     List<ProjectionPropertyView> properties, List<ProjectionPropertyGroupView> groups,
                                     Map<String, ProjectionLinkView> links, Map<String, ProjectionBinaryLinkView> binaryLinks,
                                     List<SortableFieldView> sortableFields) {
}
