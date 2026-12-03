package org.ntrloc.graph.changeset;

import org.ntrloc.graph.db.partition.authorization.GrantsApi;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.GrantsView;
import org.ntrloc.graph.db.partition.authorization.repository.UserGrantsView;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

// Access as a changeset has it. Grants are compiled from roles, which changesets don't hold yet
// (docs/ntrloc-changesets-plan.md Phase 1), so a changeset sees live's grants, through users' groups as the
// changeset has them (ChangesetGroupStoreReader). Also the changeset's notices of live changes: the only writer
// of ChangesetNoticeStore.
@Service
public class ChangesetAccessService {

    private final GrantStoreReader liveGrants;
    private final ChangesetNoticeStore notices;
    private final ChangesetChangeLog changesetLog;
    private final ChangesetGroupStoreReader groups;
    private final ChangesetService changesets;

    public ChangesetAccessService(GrantStoreReader liveGrants, ChangesetNoticeStore notices, ChangesetChangeLog changesetLog,
                                  ChangesetGroupStoreReader groups, ChangesetService changesets) {
        this.liveGrants = liveGrants;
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

    /** The grants a changeset sees: live's (roles aren't held in changesets yet). */
    public GrantsView getGrantsView() {
        return liveGrants.getGrantsView();
    }

    /** As AccessService.getUserGrants, as the changeset has it: the user, with their groups in the changeset. */
    public UserGrantsView getUserGrants(UUID changesetId, NtrlocPrincipal user) {
        return user.isAdmin() ? UserGrantsView.forAdmin() : getGrantsView().forUser(user.id(), effectiveGroupIds(changesetId, user.id()));
    }

    /** The groups the user is in, as the changeset has them: their memberships and everything above them. */
    public Set<UUID> effectiveGroupIds(UUID changesetId, UUID userId) {
        return groups.view(changesetId).effectiveGroupIds(userId);
    }

    /** Whether the principal is there in the changeset: users are live's, groups the changeset's. */
    public boolean exists(UUID changesetId, GrantsApi.PrincipalRef principal, GrantsApi grantsApi) {
        return "group".equals(principal.kind()) ? groups.view(changesetId).find(principal.id()).isPresent() : grantsApi.isUser(principal.id());
    }
}
