/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * A request to start a state machine on an item (transitionId null: the START state's transition) or to execute one of
 * its transitions. Not part of the JSON MutationRequest: state changes only through a transition, never as a raw value
 * a client sets.
 *
 * @param itemId the item
 * @param stateMachineName the state machine
 * @param transitionId the transition; null to start the machine
 */
public record StateTransitionRequest(UUID itemId, String stateMachineName, @Nullable UUID transitionId) {

    /**
     * A request to start a state machine.
     *
     * @param itemId the item
     * @param stateMachineName the state machine
     * @return the request
     */
    public static StateTransitionRequest start(UUID itemId, String stateMachineName) {
        return new StateTransitionRequest(itemId, stateMachineName, null);
    }

    /**
     * A request to take a transition.
     *
     * @param itemId the item
     * @param stateMachineName the state machine
     * @param transitionId the transition
     * @return the request
     */
    public static StateTransitionRequest transition(UUID itemId, String stateMachineName, UUID transitionId) {
        return new StateTransitionRequest(itemId, stateMachineName, transitionId);
    }

    /**
     * Whether it starts the machine.
     *
     * @return whether it does
     */
    public boolean isStart() {
        return transitionId == null;
    }
}
