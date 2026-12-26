/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.ntrloc.graph.configuration.access.SandboxAccessService;
import org.ntrloc.graph.configuration.sandbox.SandboxScope;
import org.ntrloc.graph.configuration.schema.view.UserSchemaService;
import org.ntrloc.graph.configuration.schema.view.user.CreateSchemaView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionSchemaView;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The schema API inside a sandbox: live's schema as the user sees it with their sandbox grants, groups and roles. An
 * admin may read it as another user (On-Behalf-Of, as on /api/schema).
 */
@RestController
@RequestMapping("/api/sandbox/{sandboxId}/schema")
public class SandboxSchemaController {

    private final UserSchemaService userSchemaService;
    private final SandboxAccessService sandboxAccessService;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param userSchemaService builds the user's schema
     * @param sandboxAccessService reads users' grants in the sandbox
     * @param principalResolver who is asking
     */
    public SandboxSchemaController(UserSchemaService userSchemaService, SandboxAccessService sandboxAccessService,
                                   ExternalPrincipalResolver principalResolver) {
        this.principalResolver = principalResolver;
        this.userSchemaService = userSchemaService;
        this.sandboxAccessService = sandboxAccessService;
    }

    @GetMapping("/projection")
    ProjectionSchemaView getProjectionSchema(SandboxScope scope, Authentication authentication,
                                             @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        var reader = scope.actingFor(principalResolver.resolveOnBehalf(authentication, onBehalfOf));
        return userSchemaService.getProjectionSchema(sandboxAccessService.getUserGrants(reader));
    }

    @GetMapping("/create")
    CreateSchemaView getCreateSchema(SandboxScope scope, Authentication authentication,
                                     @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        var reader = scope.actingFor(principalResolver.resolveOnBehalf(authentication, onBehalfOf));
        return userSchemaService.getCreateSchema(sandboxAccessService.getUserGrants(reader), reader.user().id(),
                sandboxAccessService.effectiveGroupIds(reader), sandboxAccessService.heldRoles(reader));
    }
}
