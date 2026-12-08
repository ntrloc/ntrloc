package org.ntrloc.graph.changeset;

import org.ntrloc.graph.db.partition.authorization.GrantsApi;
import org.ntrloc.graph.db.partition.authorization.GrantsApi.GrantTargets;
import org.ntrloc.graph.db.partition.authorization.GrantsApi.PrincipalPermissions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// The grants API inside a changeset: the same shapes as GrantsAdminController, at
// /api/changesets/{changesetId}/admin/grants, read-only. Grants are compiled from roles and aren't changeseted
// (docs/ntrloc-roles-plan.md A.4), so a changeset shows live's.
@RestController
@RequestMapping({"/api/changesets/{changesetId}/admin/grants", "/api/sandbox/{sandboxId}/changeset/admin/grants"})
public class ChangesetGrantsAdminController {

    private final GrantsApi grantsApi;
    private final ChangesetAccessService changesetAccessService;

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
