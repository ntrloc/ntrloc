package org.ntrloc.graph.changeset;

import org.ntrloc.graph.events.ClusterEvent;
import org.ntrloc.graph.events.ClusterEventVisibility;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.springframework.stereotype.Component;

// "changesetChanged" (ChangesetService) goes to admins only: changesets are theirs.
@Component
public class ChangesetChangedVisibility implements ClusterEventVisibility {

    @Override
    public boolean supports(String eventType) {
        return ChangesetService.CHANGESET_CHANGED.equals(eventType);
    }

    @Override
    public boolean isVisible(ClusterEvent event, NtrlocPrincipal principal) {
        return principal.isAdmin();
    }
}
