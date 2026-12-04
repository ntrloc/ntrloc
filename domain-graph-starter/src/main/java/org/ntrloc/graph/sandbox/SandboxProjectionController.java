package org.ntrloc.graph.sandbox;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.RequestHeader;
import org.ntrloc.graph.db.EntityReadService;
import org.ntrloc.graph.projection.CollectionProjectionSpec;
import org.ntrloc.graph.projection.ItemProjectionSpec;
import org.ntrloc.graph.projection.ProjectedItem;
import org.ntrloc.graph.projection.ProjectionController;
import org.ntrloc.graph.projection.ProjectionResult;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// The projection API inside a sandbox: live's items, read with the user's sandbox grants, and with the sandbox's own
// categories for the types its changeset's pipelines change (SandboxCategories). An admin may read as another user
// (On-Behalf-Of, as on /api/projection): their grants in the sandbox.
@RestController
@RequestMapping("/api/sandbox/{sandboxId}/projection")
public class SandboxProjectionController {

    private final EntityReadService entityReadService;
    private final SandboxAccessService sandboxAccessService;
    private final SandboxCategories sandboxCategories;
    private final ExternalPrincipalResolver principalResolver;

    public SandboxProjectionController(EntityReadService entityReadService, SandboxAccessService sandboxAccessService,
                                       SandboxCategories sandboxCategories, ExternalPrincipalResolver principalResolver) {
        this.sandboxCategories = sandboxCategories;
        this.principalResolver = principalResolver;
        this.entityReadService = entityReadService;
        this.sandboxAccessService = sandboxAccessService;
    }

    @PostMapping("/collection")
    ResponseEntity<ProjectionResult> collection(SandboxScope scope, @RequestBody CollectionProjectionSpec spec, HttpServletRequest request,
                                                Authentication authentication,
                                                @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        var reader = scope.actingFor(principalResolver.resolveOnBehalf(authentication, onBehalfOf));
        return ResponseEntity.ok(entityReadService.project(spec, ProjectionController.baseUrl(request), sandboxAccessService.getUserGrants(reader),
                sandboxCategories.categorySource(scope)));
    }

    @PostMapping("/item")
    ResponseEntity<ProjectedItem> item(SandboxScope scope, @RequestBody ItemProjectionSpec spec, HttpServletRequest request,
                                       Authentication authentication,
                                       @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        var reader = scope.actingFor(principalResolver.resolveOnBehalf(authentication, onBehalfOf));
        return entityReadService.project(spec, ProjectionController.baseUrl(request), sandboxAccessService.getUserGrants(reader),
                        sandboxCategories.categorySource(scope))
                .map(ResponseEntity::ok)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such item"));
    }
}
