package org.ntrloc.graph.mutation;

import org.ntrloc.graph.db.EntityWriteService;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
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

@RestController
@RequestMapping("/api/mutation")
public class MutationController {

    // Goes through EntityWriteService, not MutationRequestProcessor directly -- EntityWriteService is now
    // the single entry point for both directions of the entity system (reads via project(),
    // writes via mutate()); MutationRequestProcessor is an implementation detail behind it.
    private final EntityWriteService entityWriteService;
    private final ExternalPrincipalResolver principalResolver;

    public MutationController(EntityWriteService entityWriteService, ExternalPrincipalResolver principalResolver) {
        this.entityWriteService = entityWriteService;
        this.principalResolver = principalResolver;
    }

    @PostMapping
    ResponseEntity<?> mutate(@RequestBody MutationRequest request, Authentication authentication, @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        try {
            // Never returns null (throws 401 instead), which entityWriteService.mutate() demands via
            // @PreAuthorize (see docs/ntrloc-principal-enforcement-plan.md, Part C).
            // An admin's On-Behalf-Of request runs as that user, recorded as impersonated by the admin.
            NtrlocPrincipal principal = principalResolver.resolveOnBehalf(authentication, onBehalfOf);
            return ResponseEntity.ok(entityWriteService.mutate(request, principal));
        } catch (MutationValidationException e) {
            return ResponseEntity.badRequest().body(new MutationErrorResponse(e.errors()));
        }
    }

    // The same request, checked and not executed: whether it's ready, and what it still needs
    // (docs/ntrloc-conformance-discussion-notes.md §50). For a UI assembling a request, and for API clients alike.
    @PostMapping("/validate")
    ResponseEntity<MutationValidation> validate(@RequestBody MutationRequest request, Authentication authentication,
                                                @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        NtrlocPrincipal principal = principalResolver.resolveOnBehalf(authentication, onBehalfOf);
        return ResponseEntity.ok(entityWriteService.validate(request, principal));
    }

    // Confirms a transaction previously submitted with commit=false. transactionId comes back from
    // that earlier call's MutationResponse.
    @PostMapping("/{transactionId}/commit")
    ResponseEntity<?> commit(@PathVariable UUID transactionId) {
        return ResponseEntity.ok(entityWriteService.confirmCommit(transactionId));
    }

    // Discards a transaction previously submitted with commit=false.
    @PostMapping("/{transactionId}/abort")
    ResponseEntity<?> abort(@PathVariable UUID transactionId) {
        return ResponseEntity.ok(entityWriteService.confirmAbort(transactionId));
    }
}
