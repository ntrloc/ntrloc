package org.ntrloc.graph.draft;

import org.ntrloc.graph.db.partition.authorization.UserSchemaService;
import org.ntrloc.graph.db.partition.schema.definition.view.user.UserSchemaView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// The schema API inside a draft: live's schema as the user sees it with their draft grants and groups.
@RestController
@RequestMapping("/api/drafts/{draftId}/schema")
public class DraftSchemaController {

    private final UserSchemaService userSchemaService;
    private final DraftAccessService draftAccessService;

    public DraftSchemaController(UserSchemaService userSchemaService, DraftAccessService draftAccessService) {
        this.userSchemaService = userSchemaService;
        this.draftAccessService = draftAccessService;
    }

    @GetMapping
    UserSchemaView getSchema(DraftScope scope) {
        return userSchemaService.getSchema(draftAccessService.getUserGrants(scope), scope.user().id(),
                draftAccessService.effectiveGroupIds(scope));
    }
}
