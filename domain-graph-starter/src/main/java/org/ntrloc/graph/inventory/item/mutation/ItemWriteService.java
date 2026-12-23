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

// Entity Write (docs/ntrloc-architecture-rationalization.md §5): mutations, their two-phase confirmation,
// and state machine starts and transitions -- all through MutationRequestProcessor, the one write path.
// MutationRequestProcessor does its own permission checks; @PreAuthorize guarantees a principal.
@Service
public class ItemWriteService {

    private final MutationRequestProcessor mutationRequestProcessor;

    public ItemWriteService(MutationRequestProcessor mutationRequestProcessor) {
        this.mutationRequestProcessor = mutationRequestProcessor;
    }

    @PreAuthorize("#principal != null")
    public MutationResponse mutate(MutationRequest request, NtrlocPrincipal principal) {
        return mutationRequestProcessor.process(request, principal);
    }

    /** What the request still needs before it can be executed; nothing is written (docs/ntrloc-conformance-discussion-notes.md §50). */
    @PreAuthorize("#principal != null")
    public MutationValidationResponse validate(MutationRequest request, NtrlocPrincipal principal) {
        return mutationRequestProcessor.validate(request, principal);
    }

    public CommitResponse confirmCommit(UUID transactionId) {
        return mutationRequestProcessor.confirmCommit(transactionId);
    }

    public AbortResponse confirmAbort(UUID transactionId) {
        return mutationRequestProcessor.confirmAbort(transactionId);
    }

    @PreAuthorize("#principal != null")
    public void startStateMachine(UUID itemId, String stateMachineName, NtrlocPrincipal principal) {
        mutationRequestProcessor.processTransition(StateTransitionRequest.start(itemId, stateMachineName), principal);
    }

    @PreAuthorize("#principal != null")
    public void executeTransition(UUID itemId, String stateMachineName, UUID transitionId, NtrlocPrincipal principal) {
        mutationRequestProcessor.processTransition(StateTransitionRequest.transition(itemId, stateMachineName, transitionId), principal);
    }
}
