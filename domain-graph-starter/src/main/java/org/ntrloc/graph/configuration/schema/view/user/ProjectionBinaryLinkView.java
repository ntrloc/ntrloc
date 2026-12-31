/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.user;

import org.springframework.lang.Nullable;

import java.util.List;

/**
 * A binary link the caller can read, as an item type holds binaries through it: what it takes, how many, and what they
 * can read of its own properties. What they may do with an item's binaries is that item's (ItemEdit.BinaryLink).
 *
 * @param description its description
 * @param accepts the binary type or trait it takes; null for any binary
 * @param min how many an item must hold through it
 * @param max how many it may hold; null for any number
 * @param properties what they can read of it
 * @param groups the groups of those
 */
public record ProjectionBinaryLinkView(@Nullable String description, @Nullable String accepts, int min, @Nullable Integer max,
                                       List<ProjectionPropertyView> properties, List<ProjectionPropertyGroupView> groups) {
}
