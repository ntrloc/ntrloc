/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;
import java.util.UUID;

/**
 * Compares the current state, by id, within whatever state machine the enclosing StepToStateMachine context named --
 * the context names the machine, this names the state, deliberately kept separate (see StepToStateMachine).
 *
 * @param subject what it reads; inherited when absent
 * @param stateId the state
 */
public record StateEqualsPredicate(Context subject, UUID stateId) implements StateMachinePredicate {
}
