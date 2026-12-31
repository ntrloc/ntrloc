/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.user;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * A binary type, as ProjectionItemTypeView is an item type: its properties, and its links to other binaries by the name
 * this type gives each (each a ProjectionLinkView, its targets the binary types or traits at the far end). Binaries are
 * read through the items holding them; what may be read of a binary type isn't granted apart from that.
 *
 * @param name the binary type
 * @param description its description
 * @param abstractType whether it's abstract
 * @param supertype its parent
 * @param properties its properties
 * @param groups the groups of those
 * @param links its links to other binaries, by this type's name for each
 */
public record ProjectionBinaryTypeView(String name, @Nullable String description, boolean abstractType, @Nullable String supertype,
                                       List<ProjectionPropertyView> properties, List<ProjectionPropertyGroupView> groups,
                                       Map<String, ProjectionLinkView> links) {
}
