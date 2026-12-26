/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import tools.jackson.databind.JsonNode;
import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * Its states are named by id (fromStateId / toStateId) or, for one created earlier in the same batch, by its refId
 * instead (fromState / toState). refId is optional: a caller's tag for the new transition, so a
 * SetStateMachineLayoutMutation later in the batch can draw it before it has an id.
 *
 * @param fromStateId the state it leaves, by id
 * @param toStateId the state it enters, by id
 * @param name its name
 * @param description its description
 * @param processId the process run on taking it
 * @param guardCondition the condition that must hold to take it
 * @param fromState instead of fromStateId: a state created earlier in the batch, by refId
 * @param toState instead of toStateId: a state created earlier in the batch, by refId
 * @param refId a tag later mutations in the batch can name it by; optional
 */
public record CreateTransitionMutation(@Nullable UUID fromStateId, @Nullable UUID toStateId, String name, @Nullable String description,
                                       @Nullable String processId, @Nullable JsonNode guardCondition,
                                       @Nullable String fromState, @Nullable String toState, @Nullable String refId)
        implements DefinitionMutation {

    /**
     * A transition between existing states, with no refId.
     *
     * @param fromStateId the state it leaves, by id
     * @param toStateId the state it enters, by id
     * @param name its name
     * @param description its description
     * @param processId the process run on taking it
     * @param guardCondition the condition that must hold to take it
     */
    public CreateTransitionMutation(UUID fromStateId, UUID toStateId, String name, @Nullable String description,
                                    @Nullable String processId, @Nullable JsonNode guardCondition) {
        this(fromStateId, toStateId, name, description, processId, guardCondition, null, null, null);
    }
}
