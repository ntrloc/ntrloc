package org.ntrloc.graph.sandbox;

import jakarta.servlet.http.HttpServletRequest;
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

// The projection API inside a sandbox: live's items, read with the user's sandbox grants. Items aren't held
// in changesets, so only what the user may see changes.
@RestController
@RequestMapping("/api/sandbox/{sandboxId}/projection")
public class SandboxProjectionController {

    private final EntityReadService entityReadService;
    private final SandboxAccessService sandboxAccessService;

    public SandboxProjectionController(EntityReadService entityReadService, SandboxAccessService sandboxAccessService) {
        this.entityReadService = entityReadService;
        this.sandboxAccessService = sandboxAccessService;
    }

    @PostMapping("/collection")
    ResponseEntity<ProjectionResult> collection(SandboxScope scope, @RequestBody CollectionProjectionSpec spec, HttpServletRequest request) {
        return ResponseEntity.ok(entityReadService.project(spec, ProjectionController.baseUrl(request), sandboxAccessService.getUserGrants(scope)));
    }

    @PostMapping("/item")
    ResponseEntity<ProjectedItem> item(SandboxScope scope, @RequestBody ItemProjectionSpec spec, HttpServletRequest request) {
        return entityReadService.project(spec, ProjectionController.baseUrl(request), sandboxAccessService.getUserGrants(scope))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
