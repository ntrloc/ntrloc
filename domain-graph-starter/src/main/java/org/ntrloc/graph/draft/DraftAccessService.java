package org.ntrloc.graph.draft;

import org.ntrloc.graph.db.partition.authorization.GrantsApi;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.GrantsView;
import org.ntrloc.graph.db.partition.authorization.repository.UserGrantsView;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

// Access inside a draft. Grants are compiled from roles and aren't drafted (docs/ntrloc-roles-plan.md A.4;
// role drafting comes with changesets), so a draft sees live's grants, through users' groups as the draft
// has them (DraftGroupStoreReader). Also the draft's notices of live changes: the only writer of
// DraftNoticeStore.
@Service
public class DraftAccessService {

    private final GrantStoreReader liveGrants;
    private final DraftNoticeStore notices;
    private final DraftChangeLog draftLog;
    private final DraftGroupStoreReader groups;

    public DraftAccessService(GrantStoreReader liveGrants, DraftNoticeStore notices, DraftChangeLog draftLog, DraftGroupStoreReader groups) {
        this.liveGrants = liveGrants;
        this.notices = notices;
        this.draftLog = draftLog;
        this.groups = groups;
    }

    /**
     * Live changes the draft hasn't acknowledged (docs/ntrloc-system-model-notes.md §13.6): informational, so
     * never in apply's way. One per element: its latest change, and how many there were.
     */
    public List<DraftNotice> notices(DraftScope scope) {
        return notices.open(scope.draftId(), scope.draft().changelogPosition());
    }

    /** Acknowledges one element's live changes, up to the entry seen; recorded in the draft's log. */
    @Transactional
    public void acknowledge(DraftScope scope, String elementKey, long seq) {
        if (!notices.holdOpen(scope.draftId())) throw new DraftService.DraftNotFoundException();
        notices.acknowledge(scope.draftId(), elementKey, seq, scope.user().id());
        draftLog.append(scope.draftId(), "notice.acknowledged", elementKey, List.of(), null, java.util.Map.of("seq", seq));
    }

    /** The grants a draft sees: live's (grants aren't drafted). */
    public GrantsView getGrantsView() {
        return liveGrants.getGrantsView();
    }

    /** As AccessService.getUserGrants, in the draft: the scope's user, with their groups in the draft. */
    public UserGrantsView getUserGrants(DraftScope scope) {
        var user = scope.user();
        return user.isAdmin() ? UserGrantsView.forAdmin()
                : getGrantsView().forUser(user.id(), groups.view(scope.draftId()).effectiveGroupIds(user.id()));
    }

    /** The groups the user is in, in the draft: their memberships and everything above them. */
    public Set<UUID> effectiveGroupIds(DraftScope scope) {
        return groups.view(scope.draftId()).effectiveGroupIds(scope.user().id());
    }

    /** Whether the principal is there in the draft: users are live's, groups the draft's. */
    public boolean exists(UUID draftId, GrantsApi.PrincipalRef principal, GrantsApi grantsApi) {
        return "group".equals(principal.kind()) ? groups.view(draftId).find(principal.id()).isPresent() : grantsApi.isUser(principal.id());
    }
}
