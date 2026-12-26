/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.lang.Nullable;

/**
 * A binary type as an item type is shown: its properties and its binary–binary links, its own and those it has from its
 * traits and supertypes (each tagged definedIn, as an item type's are), and the mime types that make content this type.
 * Binary properties have no groups; groups is always empty, as for an item type without any.
 *
 * @param id the binary type
 * @param name its name
 * @param description its description
 * @param traits its traits
 * @param properties its properties
 * @param groups its groups
 * @param links its binary–binary links, by name
 * @param supertypeId its supertype
 * @param abstractType whether it's abstract
 * @param mimeTypes the mime types that make content this type
 */
public record AdminBinaryTypeView(UUID id, String name, @Nullable String description, List<TraitRefView> traits,
                                  List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups,
                                  Map<String, List<AdminBinaryBinaryLinkPerspectiveView>> links, @Nullable UUID supertypeId,
                                  boolean abstractType, List<String> mimeTypes) {
}
