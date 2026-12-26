/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.user;

import org.springframework.lang.Nullable;

import java.util.List;

/**
 * One end of a link the caller can read, as the item type they read it from calls it. {@code targets}: the item types
 * at the far end they can read; {@code reverse}: what the far end calls the link.
 *
 * @param description its description
 * @param targets the item types at the far end they can read
 * @param reverse what the far end calls the link
 * @param properties what they can read of it
 * @param groups the groups of those
 */
public record ProjectionLinkView(@Nullable String description, List<String> targets, String reverse, List<ProjectionPropertyView> properties,
                                 List<ProjectionPropertyGroupView> groups) {
}
