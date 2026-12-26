/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** An item's state machines: starting one, and taking a transition. */
@RestController
@RequestMapping("/api/item/{itemId}")
public class ItemController {

    private final ItemWriteService itemWriteService;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param itemWriteService writes items
     * @param principalResolver who is asking
     */
    public ItemController(ItemWriteService itemWriteService, ExternalPrincipalResolver principalResolver) {
        this.itemWriteService = itemWriteService;
        this.principalResolver = principalResolver;
    }

    /** Begin the item's participation in a state machine (enters the START target state). */
    @PostMapping("/state-machines/{stateMachineName}/start")
    ResponseEntity<Void> startStateMachine(@PathVariable UUID itemId, @PathVariable String stateMachineName,
                                            Authentication authentication) {
        itemWriteService.startStateMachine(itemId, stateMachineName, principalResolver.resolve(authentication));
        return ResponseEntity.noContent().build();
    }

    /** Advance an active state machine along one outgoing transition (by id). */
    @PostMapping("/state-machines/{stateMachineName}/transitions/{transitionId}")
    ResponseEntity<Void> executeTransition(@PathVariable UUID itemId, @PathVariable String stateMachineName,
                                            @PathVariable UUID transitionId,
                                            Authentication authentication) {
        itemWriteService.executeTransition(itemId, stateMachineName, transitionId, principalResolver.resolve(authentication));
        return ResponseEntity.noContent().build();
    }
}
