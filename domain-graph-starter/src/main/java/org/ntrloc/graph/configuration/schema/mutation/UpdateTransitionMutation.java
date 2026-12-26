/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import tools.jackson.databind.JsonNode;
import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * fromState / toState, when given, move the transition to lead from or to another state of the same machine -- the same
 * transition, so what refers to it (category grants) stays with it. Each is a state's id, or the refId of a state
 * created earlier in the same batch.
 *
 * @param id the transition
 * @param name its name
 * @param description its description
 * @param processId the process run on taking it
 * @param guardCondition the condition that must hold to take it
 * @param fromState a state for it to lead from: its id, or a refId from earlier in the batch
 * @param toState a state for it to lead to: its id, or a refId from earlier in the batch
 */
public record UpdateTransitionMutation(UUID id, String name, @Nullable String description, @Nullable String processId,
                                       @Nullable JsonNode guardCondition, @Nullable String fromState, @Nullable String toState)
        implements DefinitionMutation {

    /**
     * An update that leaves the transition where it is.
     *
     * @param id the transition
     * @param name its name
     * @param description its description
     * @param processId the process run on taking it
     * @param guardCondition the condition that must hold to take it
     */
    public UpdateTransitionMutation(UUID id, String name, @Nullable String description, @Nullable String processId,
                                    @Nullable JsonNode guardCondition) {
        this(id, name, description, processId, guardCondition, null, null);
    }
}
