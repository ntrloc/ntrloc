/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.user;

import org.springframework.lang.Nullable;

import java.util.List;

/**
 * A binary link the caller may fill when creating. {@code accepts}: the binary type or trait it takes (null: any binary);
 * {@code min} and {@code max} (null: any number): how many binaries a new item needs and may hold; its properties: what
 * they may set on each link.
 *
 * @param description its description
 * @param accepts the binary type or trait it takes; null for any
 * @param min how many binaries a new item needs
 * @param max how many it may hold; null for any number
 * @param properties what may be set on each link
 * @param groups the groups of those
 */
public record CreateBinaryLinkView(@Nullable String description, @Nullable String accepts, int min, @Nullable Integer max,
                                   List<CreatePropertyView> properties, List<CreatePropertyGroupView> groups) {
}
