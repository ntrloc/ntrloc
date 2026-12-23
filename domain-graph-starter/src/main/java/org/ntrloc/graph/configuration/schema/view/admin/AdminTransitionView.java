/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import tools.jackson.databind.JsonNode;
import org.springframework.lang.Nullable;

import java.util.UUID;

public record AdminTransitionView(UUID id, UUID toStateId, String toStateName, String name, @Nullable String description, @Nullable String processId, @Nullable JsonNode guardCondition) {
}
