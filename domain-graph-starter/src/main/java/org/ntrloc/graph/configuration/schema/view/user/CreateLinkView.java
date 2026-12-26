/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.user;

import org.springframework.lang.Nullable;

import java.util.List;

/**
 * A link end the caller may add when creating. {@code targets}: the item types at the far end they can read;
 * {@code min} and {@code max} (null: any number): how many a new item needs and may have; its properties: what they
 * may set on it.
 *
 * @param description its description
 * @param targets the item types at the far end they can read
 * @param min how many a new item needs
 * @param max how many it may have; null for any number
 * @param properties what they may set on it
 * @param groups the groups of those
 */
public record CreateLinkView(@Nullable String description, List<String> targets, int min, @Nullable Integer max,
                             List<CreatePropertyView> properties, List<CreatePropertyGroupView> groups) {
}
