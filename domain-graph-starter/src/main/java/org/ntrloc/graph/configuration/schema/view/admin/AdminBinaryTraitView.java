/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.lang.Nullable;

/** A binary trait as an item trait is shown: its own properties and binary–binary links. */
public record AdminBinaryTraitView(UUID id, String name, @Nullable String description, List<AdminPropertyDefinitionView> properties,
                                   List<AdminPropertyGroupView> groups, Map<String, List<AdminBinaryBinaryLinkPerspectiveView>> links) {
}
