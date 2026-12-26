/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import tools.jackson.databind.JsonNode;
import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * A transition, as the schema editor shows it.
 *
 * @param id the transition
 * @param toStateId the state it enters
 * @param toStateName that state's name
 * @param name its name
 * @param description its description
 * @param processId the process run on taking it
 * @param guardCondition the condition that must hold to take it
 */
public record AdminTransitionView(UUID id, UUID toStateId, String toStateName, String name, @Nullable String description, @Nullable String processId, @Nullable JsonNode guardCondition) {
}
