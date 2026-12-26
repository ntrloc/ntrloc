/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access;

import org.ntrloc.graph.configuration.access.group.ChangesetGroupStoreReader;
import org.ntrloc.graph.configuration.access.role.ChangesetRoleService;
import org.ntrloc.graph.configuration.access.grant.GrantsApi;
import org.ntrloc.graph.configuration.access.role.HeldRoles;
import org.ntrloc.graph.configuration.access.role.RoleCompiler;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.access.grant.GrantsView;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Access as a changeset has it: grants compiled from its roles (live's, with its changes), in memory, held through
 * users' groups as it has them (ChangesetGroupStoreReader).
 */
@Service
public class ChangesetAccessService {

    private final ChangesetRoleService roles;
    private final RoleCompiler compiler;
    private final SchemaService schema;
    private final ChangesetGroupStoreReader groups;

    /**
     * Creates the service.
     *
     * @param roles the changeset's roles
     * @param compiler compiles roles to grants
     * @param schema reads the schema
     * @param groups the changeset's groups
     */
    public ChangesetAccessService(ChangesetRoleService roles, RoleCompiler compiler, SchemaService schema, ChangesetGroupStoreReader groups) {
        this.roles = roles;
        this.compiler = compiler;
        this.schema = schema;
        this.groups = groups;
    }

    /**
     * The grants the changeset's roles make, compiled on each read.
     *
     * @param changesetId the changeset
     * @return the grants
     */
    public GrantsView getGrantsView(UUID changesetId) {
        var changesetRoles = roles.roles(changesetId);
        return compiler.grantsView(changesetRoles.roles(), changesetRoles.assignments(), schema.getAdminSchema());
    }

    /**
     * The roles users hold as the changeset has them.
     *
     * @param changesetId the changeset
     * @return the roles held
     */
    public HeldRoles heldRoles(UUID changesetId) {
        return roles.roles(changesetId)::held;
    }

    /**
     * As AccessService.getUserGrants, as the changeset has it: the user, with their groups in the changeset.
     *
     * @param changesetId the changeset
     * @param user the user
     * @return the grants
     */
    public UserGrantsView getUserGrants(UUID changesetId, NtrlocPrincipal user) {
        return user.isAdmin() ? UserGrantsView.forAdmin() : getGrantsView(changesetId).forUser(user.id(), effectiveGroupIds(changesetId, user.id()));
    }

    /**
     * The groups the user is in, as the changeset has them: their memberships and everything above them.
     *
     * @param changesetId the changeset
     * @param userId the user
     * @return the groups' ids
     */
    public Set<UUID> effectiveGroupIds(UUID changesetId, UUID userId) {
        return groups.view(changesetId).effectiveGroupIds(userId);
    }

    /**
     * Whether the principal is there in the changeset: users are live's, groups the changeset's.
     *
     * @param changesetId the changeset
     * @param principal the principal
     * @param grantsApi tells users from groups
     * @return whether it is
     */
    public boolean exists(UUID changesetId, GrantsApi.PrincipalRef principal, GrantsApi grantsApi) {
        return "group".equals(principal.kind()) ? groups.view(changesetId).find(principal.id()).isPresent() : grantsApi.isUser(principal.id());
    }
}
