/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access;

import org.ntrloc.graph.configuration.sandbox.SandboxScope;
import org.ntrloc.graph.configuration.access.role.HeldRoles;
import org.ntrloc.graph.configuration.access.role.RoleStoreReader;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.UUID;

/**
 * Access inside a sandbox: live's, with the sandbox's changeset applied (ChangesetAccessService: its roles, groups and
 * memberships), or live's as it is when it has none.
 */
@Service
public class SandboxAccessService {

    private final ChangesetAccessService changesetAccess;
    private final AccessService liveAccess;
    private final UserGroupStore liveGroups;
    private final RoleStoreReader liveRoles;

    /**
     * Creates the service.
     *
     * @param changesetAccess access as a changeset has it
     * @param liveAccess live's access
     * @param liveGroups live's groups
     * @param liveRoles live's roles
     */
    public SandboxAccessService(ChangesetAccessService changesetAccess, AccessService liveAccess, UserGroupStore liveGroups,
                                RoleStoreReader liveRoles) {
        this.liveRoles = liveRoles;
        this.changesetAccess = changesetAccess;
        this.liveAccess = liveAccess;
        this.liveGroups = liveGroups;
    }

    /**
     * As AccessService.getUserGrants, in the sandbox: the scope's user, with their groups there.
     *
     * @param scope the sandbox and its user
     * @return the grants
     */
    public UserGrantsView getUserGrants(SandboxScope scope) {
        UUID changesetId = scope.changesetId();
        return changesetId == null ? liveAccess.getUserGrants(scope.user()) : changesetAccess.getUserGrants(changesetId, scope.user());
    }

    /**
     * The roles users hold in the sandbox: for what they may set when creating.
     *
     * @param scope the sandbox and its user
     * @return the roles held
     */
    public HeldRoles heldRoles(SandboxScope scope) {
        UUID changesetId = scope.changesetId();
        return changesetId == null ? liveRoles::getHeldRoles : changesetAccess.heldRoles(changesetId);
    }

    /**
     * The groups the user is in, in the sandbox: their memberships and everything above them.
     *
     * @param scope the sandbox and its user
     * @return the groups' ids
     */
    public Set<UUID> effectiveGroupIds(SandboxScope scope) {
        UUID changesetId = scope.changesetId();
        return changesetId == null ? liveGroups.getUserGroupIdsForUser(scope.user().id())
                : changesetAccess.effectiveGroupIds(changesetId, scope.user().id());
    }
}
