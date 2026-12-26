/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import java.util.List;
import java.util.UUID;

/**
 * An item–binary link type: its own properties and groups. Its perspective is on the item type or trait it belongs to.
 *
 * @param id the link type
 * @param properties its properties
 * @param groups its groups
 */
public record AdminBinaryLinkView(UUID id, List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
}
