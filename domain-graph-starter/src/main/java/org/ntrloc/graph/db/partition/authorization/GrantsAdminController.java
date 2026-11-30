package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.GrantsApi.GrantTargets;
import org.ntrloc.graph.db.partition.authorization.GrantsApi.PrincipalPermissions;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreReader;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// The grants API, live and read-only: a principal's permissions, as compiled from the roles it holds
// (docs/ntrloc-roles-plan.md A.4), and what can be granted. Roles are managed at /api/admin/roles.
@RestController
@RequestMapping("/api/admin/grants")
public class GrantsAdminController {

    private final GrantsApi grantsApi;
    private final GrantStoreReader grantReader;
    private final AccessService accessService;
    private final ExternalPrincipalResolver principalResolver;

    public GrantsAdminController(GrantsApi grantsApi, GrantStoreReader grantReader, AccessService accessService,
                                 ExternalPrincipalResolver principalResolver) {
        this.grantsApi = grantsApi;
        this.grantReader = grantReader;
        this.accessService = accessService;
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
