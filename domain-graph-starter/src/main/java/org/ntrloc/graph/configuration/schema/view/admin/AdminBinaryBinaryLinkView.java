/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import java.util.List;
import java.util.UUID;

/**
 * A binary–binary link type: its properties, as AdminLinkView has an item link's. Groups is always empty.
 *
 * @param id the link type
 * @param properties its properties
 * @param groups its groups
 */
public record AdminBinaryBinaryLinkView(UUID id, List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
}
