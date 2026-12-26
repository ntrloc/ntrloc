/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectionResult;
import org.ntrloc.graph.configuration.sandbox.SandboxScope;
import org.ntrloc.graph.configuration.access.SandboxAccessService;
import org.ntrloc.graph.configuration.access.category.SandboxCategories;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The projection API inside a sandbox: live's items, read with the user's sandbox grants, and with the sandbox's own
 * categories for the types its changeset's pipelines change (SandboxCategories). An admin may read as another user
 * (On-Behalf-Of, as on /api/projection): their grants in the sandbox.
 */
@RestController
@RequestMapping("/api/sandbox/{sandboxId}/projection")
public class SandboxProjectionController {

    private final ItemReadService itemReadService;
    private final SandboxAccessService sandboxAccessService;
    private final SandboxCategories sandboxCategories;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param itemReadService reads items
     * @param sandboxAccessService reads users' grants in the sandbox
     * @param sandboxCategories the sandbox's categories
     * @param principalResolver who is asking
     */
    public SandboxProjectionController(ItemReadService itemReadService, SandboxAccessService sandboxAccessService,
                                       SandboxCategories sandboxCategories, ExternalPrincipalResolver principalResolver) {
        this.sandboxCategories = sandboxCategories;
        this.principalResolver = principalResolver;
        this.itemReadService = itemReadService;
        this.sandboxAccessService = sandboxAccessService;
    }

    @PostMapping("/collection")
    ResponseEntity<ProjectionResult> collection(SandboxScope scope, @RequestBody CollectionProjectionSpec spec, HttpServletRequest request,
                                                Authentication authentication,
                                                @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        var reader = scope.actingFor(principalResolver.resolveOnBehalf(authentication, onBehalfOf));
        return ResponseEntity.ok(itemReadService.project(spec, ProjectionController.baseUrl(request), sandboxAccessService.getUserGrants(reader),
                sandboxCategories.categorySource(scope)));
    }

    @PostMapping("/item")
    ResponseEntity<ProjectedItem> item(SandboxScope scope, @RequestBody ItemProjectionSpec spec, HttpServletRequest request,
                                       Authentication authentication,
                                       @RequestHeader(value = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER, required = false) @Nullable String onBehalfOf) {
        var reader = scope.actingFor(principalResolver.resolveOnBehalf(authentication, onBehalfOf));
        return itemReadService.project(spec, ProjectionController.baseUrl(request), sandboxAccessService.getUserGrants(reader),
                        sandboxCategories.categorySource(scope))
                .map(ResponseEntity::ok)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such item"));
    }
}
