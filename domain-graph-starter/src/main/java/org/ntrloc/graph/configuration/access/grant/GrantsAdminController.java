/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import org.ntrloc.graph.configuration.access.grant.GrantsApi.GrantTargets;
import org.ntrloc.graph.configuration.access.grant.GrantsApi.PrincipalPermissions;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The grants API, live and read-only: a principal's permissions, as compiled from the roles it holds, and what can be
 * granted. Roles are managed at /api/admin/roles.
 */
@RestController
@RequestMapping("/api/admin/grants")
public class GrantsAdminController {

    private final GrantsApi grantsApi;
    private final GrantStoreReader grantReader;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param grantsApi what the grants API says
     * @param grantReader reads grants
     * @param principalResolver who is asking
     */
    public GrantsAdminController(GrantsApi grantsApi, GrantStoreReader grantReader, ExternalPrincipalResolver principalResolver) {
        this.grantsApi = grantsApi;
        this.grantReader = grantReader;
        this.principalResolver = principalResolver;
    }

    @GetMapping
    List<PrincipalPermissions> getPermissions(@RequestParam("principal") List<String> principals, Authentication authentication) {
        GrantsApi.requireAdmin(principalResolver.resolve(authentication));
        return grantsApi.permissions(grantReader.getGrantsView(), principals);
    }

    @GetMapping("/targets")
    GrantTargets getTargets(Authentication authentication) {
        GrantsApi.requireAdmin(principalResolver.resolve(authentication));
        return grantsApi.targets();
    }
}
