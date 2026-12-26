/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import org.ntrloc.graph.configuration.changeset.ChangesetScope;
import org.ntrloc.graph.configuration.access.ChangesetAccessService;
import org.ntrloc.graph.configuration.access.grant.GrantsApi.GrantTargets;
import org.ntrloc.graph.configuration.access.grant.GrantsApi.PrincipalPermissions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The grants API inside a changeset: the same shapes as GrantsAdminController, at
 * /api/changesets/{changesetId}/admin/grants, read-only. Grants are compiled from roles and aren't changeseted, so a
 * changeset shows live's.
 */
@RestController
@RequestMapping({"/api/changesets/{changesetId}/admin/grants", "/api/sandbox/{sandboxId}/changeset/admin/grants"})
public class ChangesetGrantsAdminController {

    private final GrantsApi grantsApi;
    private final ChangesetAccessService changesetAccessService;

    /**
     * Creates the controller.
     *
     * @param grantsApi what the grants API says
     * @param changesetAccessService access as a changeset has it
     */
    public ChangesetGrantsAdminController(GrantsApi grantsApi, ChangesetAccessService changesetAccessService) {
        this.grantsApi = grantsApi;
        this.changesetAccessService = changesetAccessService;
    }

    @GetMapping
    List<PrincipalPermissions> getPermissions(ChangesetScope scope, @RequestParam("principal") List<String> principals) {
        GrantsApi.requireAdmin(scope.user());
        return grantsApi.permissions(changesetAccessService.getGrantsView(scope.changesetId()), principals,
                principal -> changesetAccessService.exists(scope.changesetId(), principal, grantsApi));
    }

    @GetMapping("/targets")
    GrantTargets getTargets(ChangesetScope scope) {
        GrantsApi.requireAdmin(scope.user());
        return grantsApi.targets();
    }
}
