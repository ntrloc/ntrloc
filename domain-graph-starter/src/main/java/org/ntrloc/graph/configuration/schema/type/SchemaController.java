/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.configuration.schema.view.UserSchemaService;
import org.ntrloc.graph.configuration.schema.view.user.CreateSchemaView;
import org.ntrloc.graph.configuration.schema.view.user.ProjectionSchemaView;
import org.springframework.lang.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The schema as the caller sees it (UserSchemaService), in its two parts: what may appear on what they can read, and
 * what they may create -- or, for an admin's On-Behalf-Of request, as that user does.
 */
@RestController
@RequestMapping("/api/schema")
public class SchemaController {

    private final UserSchemaService userSchemaService;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param userSchemaService builds the user's schema
     * @param principalResolver who is asking
     */
    public SchemaController(UserSchemaService userSchemaService, ExternalPrincipalResolver principalResolver) {
        this.userSchemaService = userSchemaService;
        this.principalResolver = principalResolver;
    }

    @GetMapping("/projection")
    ResponseEntity<ProjectionSchemaView> getProjectionSchema(Authentication authentication,
                                                             @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        return ResponseEntity.ok(userSchemaService.getProjectionSchema(principalResolver.resolveOnBehalf(authentication, onBehalfOf)));
    }

    @GetMapping("/create")
    ResponseEntity<CreateSchemaView> getCreateSchema(Authentication authentication,
                                                     @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        return ResponseEntity.ok(userSchemaService.getCreateSchema(principalResolver.resolveOnBehalf(authentication, onBehalfOf)));
    }
}
