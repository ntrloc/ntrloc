package org.ntrloc.graph.changeset;

import org.ntrloc.graph.db.partition.authorization.GrantsApi;
import org.ntrloc.graph.db.partition.authorization.HeldRoles;
import org.ntrloc.graph.db.partition.authorization.RoleCompiler;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.authorization.repository.GrantsView;
import org.ntrloc.graph.db.partition.authorization.repository.UserGrantsView;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

// Access as a changeset has it: grants compiled from its roles (live's, with its changes), in memory, held through
// users' groups as it has them (ChangesetGroupStoreReader). Also the changeset's notices of live changes: the only
// writer of ChangesetNoticeStore.
@Service
public class ChangesetAccessService {

    private final ChangesetRoleService roles;
    private final RoleCompiler compiler;
    private final SchemaService schema;
    private final ChangesetNoticeStore notices;
    private final ChangesetChangeLog changesetLog;
    private final ChangesetGroupStoreReader groups;
    private final ChangesetService changesets;

    public ChangesetAccessService(ChangesetRoleService roles, RoleCompiler compiler, SchemaService schema, ChangesetNoticeStore notices,
                                  ChangesetChangeLog changesetLog, ChangesetGroupStoreReader groups, ChangesetService changesets) {
        this.roles = roles;
        this.compiler = compiler;
        this.schema = schema;
        this.notices = notices;
        this.changesetLog = changesetLog;
        this.groups = groups;
        this.changesets = changesets;
    }

    /**
     * Live changes the changeset hasn't acknowledged (docs/ntrloc-system-model-notes.md §13.6): informational, so
     * never in apply's way. One per element: its latest change, and how many there were.
     */
    public List<ChangesetNotice> notices(ChangesetScope scope) {
        return notices.open(scope.changesetId(), scope.changeset().changelogPosition());
    }

    /** Acknowledges one element's live changes, up to the entry seen; recorded in the changeset's log. */
    @Transactional
    public void acknowledge(ChangesetScope scope, String elementKey, long seq) {
        changesets.holdForChange(scope, "notices");
        notices.acknowledge(scope.changesetId(), elementKey, seq, scope.user().id());
        changesetLog.append(scope.changesetId(), "notice.acknowledged", elementKey, List.of(), null, java.util.Map.of("seq", seq));
    }

    /** The grants the changeset's roles make (docs/ntrloc-changesets-plan.md step 5.3), compiled on each read. */
    public GrantsView getGrantsView(UUID changesetId) {
        var changesetRoles = roles.roles(changesetId);
        return compiler.grantsView(changesetRoles.roles(), changesetRoles.assignments(), schema.getAdminSchema());
    }

    /** The roles users hold as the changeset has them. */
    public HeldRoles heldRoles(UUID changesetId) {
        return roles.roles(changesetId)::held;
    }

    /** As AccessService.getUserGrants, as the changeset has it: the user, with their groups in the changeset. */
    public UserGrantsView getUserGrants(UUID changesetId, NtrlocPrincipal user) {
        return user.isAdmin() ? UserGrantsView.forAdmin() : getGrantsView(changesetId).forUser(user.id(), effectiveGroupIds(changesetId, user.id()));
    }

    /** The groups the user is in, as the changeset has them: their memberships and everything above them. */
    public Set<UUID> effectiveGroupIds(UUID changesetId, UUID userId) {
        return groups.view(changesetId).effectiveGroupIds(userId);
    }

    /** Whether the principal is there in the changeset: users are live's, groups the changeset's. */
    public boolean exists(UUID changesetId, GrantsApi.PrincipalRef principal, GrantsApi grantsApi) {
        return "group".equals(principal.kind()) ? groups.view(changesetId).find(principal.id()).isPresent() : grantsApi.isUser(principal.id());
    }

    /** Copies the live changes the changeset has acknowledged into its clone (docs/ntrloc-changesets-plan.md step 5.8). */
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    void copyInto(UUID original, UUID clone) {
        notices.copy(original, clone);
    }
}
