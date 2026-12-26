/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * Only ever creates NORMAL states -- the START/END pseudostates are created with the machine
 * (CreateStateMachineMutation) and are not mutable through this. refId is optional: a caller's tag for the new state,
 * so a SetStateMachineLayoutMutation later in the same batch can place it before it has an id.
 *
 * @param stateMachineId the state machine
 * @param name its name
 * @param description its description
 * @param entryProcessId the process run on entering it
 * @param exitProcessId the process run on leaving it
 * @param refId a tag later mutations in the batch can name it by; optional
 */
public record CreateStateMutation(UUID stateMachineId, String name, @Nullable String description,
                                  @Nullable String entryProcessId, @Nullable String exitProcessId,
                                  @Nullable String refId) implements DefinitionMutation {

    /**
     * A state with no refId.
     *
     * @param stateMachineId the state machine
     * @param name its name
     * @param description its description
     * @param entryProcessId the process run on entering it
     * @param exitProcessId the process run on leaving it
     */
    public CreateStateMutation(UUID stateMachineId, String name, @Nullable String description,
                               @Nullable String entryProcessId, @Nullable String exitProcessId) {
        this(stateMachineId, name, description, entryProcessId, exitProcessId, null);
    }
}
