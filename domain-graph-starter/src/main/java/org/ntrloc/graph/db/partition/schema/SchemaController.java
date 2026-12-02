package org.ntrloc.graph.db.partition.schema;

import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.db.partition.authorization.UserSchemaService;
import org.ntrloc.graph.db.partition.schema.definition.view.user.UserSchemaView;
import org.springframework.lang.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// The schema as the caller sees it (UserSchemaService) -- or, for an admin's On-Behalf-Of request, as that
// user does.
@RestController
@RequestMapping("/api/schema")
public class SchemaController {

    private final UserSchemaService userSchemaService;
    private final ExternalPrincipalResolver principalResolver;

    public SchemaController(UserSchemaService userSchemaService, ExternalPrincipalResolver principalResolver) {
        this.userSchemaService = userSchemaService;
        this.principalResolver = principalResolver;
    }

    @GetMapping
    ResponseEntity<UserSchemaView> getSchema(Authentication authentication, @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        var principal = principalResolver.resolveOnBehalf(authentication, onBehalfOf);
        return ResponseEntity.ok(userSchemaService.getSchema(principal));
    }
}
