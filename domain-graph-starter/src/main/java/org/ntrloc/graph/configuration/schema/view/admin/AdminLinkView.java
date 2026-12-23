/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import java.util.List;
import java.util.UUID;

public record AdminLinkView(UUID id, List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
}
