/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.AbortResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.CommitResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationValidationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.StateTransitionRequest;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Entity Write: mutations, their two-phase confirmation, and state machine starts and transitions -- all through
 * MutationRequestProcessor, the one write path. MutationRequestProcessor does its own permission checks; @PreAuthorize
 * guarantees a principal.
 */
@Service
public class ItemWriteService {

    private final MutationRequestProcessor mutationRequestProcessor;

    /**
     * Creates the service.
     *
     * @param mutationRequestProcessor the one write path
     */
    public ItemWriteService(MutationRequestProcessor mutationRequestProcessor) {
        this.mutationRequestProcessor = mutationRequestProcessor;
    }

    /**
     * Runs a mutation request.
     *
     * @param request the request
     * @param principal who is asking
     * @return what it did
     */
    @PreAuthorize("#principal != null")
    public MutationResponse mutate(MutationRequest request, NtrlocPrincipal principal) {
        return mutationRequestProcessor.process(request, principal);
    }

    /**
     * What the request still needs before it can be executed; nothing is written.
     *
     * @param request the request
     * @param principal who is asking
     * @return what it still needs
     */
    @PreAuthorize("#principal != null")
    public MutationValidationResponse validate(MutationRequest request, NtrlocPrincipal principal) {
        return mutationRequestProcessor.validate(request, principal);
    }

    /**
     * Commits a transaction prepared with commit=false.
     *
     * @param transactionId the transaction
     * @return the commit
     */
    public CommitResponse confirmCommit(UUID transactionId) {
        return mutationRequestProcessor.confirmCommit(transactionId);
    }

    /**
     * Discards a transaction prepared with commit=false.
     *
     * @param transactionId the transaction
     * @return the abort
     */
    public AbortResponse confirmAbort(UUID transactionId) {
        return mutationRequestProcessor.confirmAbort(transactionId);
    }

    /**
     * Starts a state machine on an item.
     *
     * @param itemId the item
     * @param stateMachineName the state machine
     * @param principal who is asking
     */
    @PreAuthorize("#principal != null")
    public void startStateMachine(UUID itemId, String stateMachineName, NtrlocPrincipal principal) {
        mutationRequestProcessor.processTransition(StateTransitionRequest.start(itemId, stateMachineName), principal);
    }

    /**
     * Takes a transition on an item.
     *
     * @param itemId the item
     * @param stateMachineName the state machine
     * @param transitionId the transition
     * @param principal who is asking
     */
    @PreAuthorize("#principal != null")
    public void executeTransition(UUID itemId, String stateMachineName, UUID transitionId, NtrlocPrincipal principal) {
        mutationRequestProcessor.processTransition(StateTransitionRequest.transition(itemId, stateMachineName, transitionId), principal);
    }
}
