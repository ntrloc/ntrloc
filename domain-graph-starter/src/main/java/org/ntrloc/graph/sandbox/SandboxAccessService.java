package org.ntrloc.graph.sandbox;

import org.ntrloc.graph.changeset.ChangesetAccessService;
import org.ntrloc.graph.db.partition.authorization.AccessService;
import org.ntrloc.graph.db.partition.authorization.HeldRoles;
import org.ntrloc.graph.db.partition.authorization.repository.RoleStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.UserGrantsView;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.UUID;

// Access inside a sandbox: live's, with the sandbox's changeset applied (ChangesetAccessService: its roles, groups
// and memberships), or live's as it is when it has none.
@Service
public class SandboxAccessService {

    private final ChangesetAccessService changesetAccess;
    private final AccessService liveAccess;
    private final UserGroupStore liveGroups;
    private final RoleStoreReader liveRoles;

    public SandboxAccessService(ChangesetAccessService changesetAccess, AccessService liveAccess, UserGroupStore liveGroups,
                                RoleStoreReader liveRoles) {
        this.liveRoles = liveRoles;
        this.changesetAccess = changesetAccess;
        this.liveAccess = liveAccess;
        this.liveGroups = liveGroups;
    }

    /** As AccessService.getUserGrants, in the sandbox: the scope's user, with their groups there. */
    public UserGrantsView getUserGrants(SandboxScope scope) {
        UUID changesetId = scope.changesetId();
        return changesetId == null ? liveAccess.getUserGrants(scope.user()) : changesetAccess.getUserGrants(changesetId, scope.user());
    }

    /** The roles users hold in the sandbox: for what they may set when creating. */
    public HeldRoles heldRoles(SandboxScope scope) {
        UUID changesetId = scope.changesetId();
        return changesetId == null ? liveRoles::getHeldRoles : changesetAccess.heldRoles(changesetId);
    }

    /** The groups the user is in, in the sandbox: their memberships and everything above them. */
    public Set<UUID> effectiveGroupIds(SandboxScope scope) {
        UUID changesetId = scope.changesetId();
        return changesetId == null ? liveGroups.getUserGroupIdsForUser(scope.user().id())
                : changesetAccess.effectiveGroupIds(changesetId, scope.user().id());
    }
}
