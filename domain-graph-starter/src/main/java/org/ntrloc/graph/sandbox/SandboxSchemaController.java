package org.ntrloc.graph.sandbox;

import org.ntrloc.graph.db.partition.authorization.UserSchemaService;
import org.ntrloc.graph.db.partition.schema.definition.view.user.UserSchemaView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// The schema API inside a sandbox: live's schema as the user sees it with their sandbox grants and groups.
@RestController
@RequestMapping("/api/sandbox/{sandboxId}/schema")
public class SandboxSchemaController {

    private final UserSchemaService userSchemaService;
    private final SandboxAccessService sandboxAccessService;

    public SandboxSchemaController(UserSchemaService userSchemaService, SandboxAccessService sandboxAccessService) {
        this.userSchemaService = userSchemaService;
        this.sandboxAccessService = sandboxAccessService;
    }

    @GetMapping
    UserSchemaView getSchema(SandboxScope scope) {
        return userSchemaService.getSchema(sandboxAccessService.getUserGrants(scope), scope.user().id(),
                sandboxAccessService.effectiveGroupIds(scope));
    }
}
