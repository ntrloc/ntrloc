/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationValidationResponse;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.lang.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Mutation requests: running, validating, committing and aborting them. */
@RestController
@RequestMapping("/api/mutation")
public class MutationController {

    /**
     * Goes through ItemWriteService, not MutationRequestProcessor directly -- ItemWriteService is now the single entry
     * point for both directions of the entity system (reads via project(), writes via mutate());
     * MutationRequestProcessor is an implementation detail behind it.
     */
    private final ItemWriteService itemWriteService;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param itemWriteService writes items
     * @param principalResolver who is asking
     */
    public MutationController(ItemWriteService itemWriteService, ExternalPrincipalResolver principalResolver) {
        this.itemWriteService = itemWriteService;
        this.principalResolver = principalResolver;
    }

    @PostMapping
    ResponseEntity<?> mutate(@RequestBody MutationRequest request, Authentication authentication, @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        // Never returns null (throws 401 instead), which itemWriteService.mutate() demands via
        // @PreAuthorize. An admin's On-Behalf-Of request runs as that user, recorded as impersonated by the admin. A
        // rejection (MutationValidationException) is answered by ApiExceptionHandler, with its errors.
        NtrlocPrincipal principal = principalResolver.resolveOnBehalf(authentication, onBehalfOf);
        return ResponseEntity.ok(itemWriteService.mutate(request, principal));
    }

    /**
     * The same request, checked and not executed: whether it's ready, and what it still needs. For a UI assembling a
     * request, and for API clients alike.
     */
    @PostMapping("/validate")
    ResponseEntity<MutationValidationResponse> validate(@RequestBody MutationRequest request, Authentication authentication,
                                                @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        NtrlocPrincipal principal = principalResolver.resolveOnBehalf(authentication, onBehalfOf);
        return ResponseEntity.ok(itemWriteService.validate(request, principal));
    }

    /**
     * Confirms a transaction previously submitted with commit=false. transactionId comes back from that earlier call's
     * MutationResponse.
     */
    @PostMapping("/{transactionId}/commit")
    ResponseEntity<?> commit(@PathVariable UUID transactionId) {
        return ResponseEntity.ok(itemWriteService.confirmCommit(transactionId));
    }

    /** Discards a transaction previously submitted with commit=false. */
    @PostMapping("/{transactionId}/abort")
    ResponseEntity<?> abort(@PathVariable UUID transactionId) {
        return ResponseEntity.ok(itemWriteService.confirmAbort(transactionId));
    }
}
