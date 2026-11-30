package org.ntrloc.graph.draft;

import org.ntrloc.graph.db.partition.authorization.GrantsApi;
import org.ntrloc.graph.db.partition.authorization.GrantsApi.GrantTargets;
import org.ntrloc.graph.db.partition.authorization.GrantsApi.PrincipalPermissions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// The grants API inside a draft: the same shapes as GrantsAdminController, at
// /api/drafts/{draftId}/admin/grants, read-only. Grants are compiled from roles and aren't drafted
// (docs/ntrloc-roles-plan.md A.4), so a draft shows live's.
@RestController
@RequestMapping("/api/drafts/{draftId}/admin/grants")
public class DraftGrantsAdminController {

    private final GrantsApi grantsApi;
    private final DraftAccessService draftAccessService;

    public DraftGrantsAdminController(GrantsApi grantsApi, DraftAccessService draftAccessService) {
        this.grantsApi = grantsApi;
        this.draftAccessService = draftAccessService;
    }

    @GetMapping
    List<PrincipalPermissions> getPermissions(DraftScope scope, @RequestParam("principal") List<String> principals) {
        GrantsApi.requireAdmin(scope.user());
        return grantsApi.permissions(draftAccessService.getGrantsView(scope), principals,
                principal -> draftAccessService.exists(scope.draftId(), principal, grantsApi));
    }

    @GetMapping("/targets")
    GrantTargets getTargets(DraftScope scope) {
        GrantsApi.requireAdmin(scope.user());
        return grantsApi.targets();
    }
}
