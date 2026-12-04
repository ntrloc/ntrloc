package org.ntrloc.graph.background;

import org.ntrloc.graph.events.ClusterEvent;
import org.ntrloc.graph.events.ClusterEventVisibility;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.springframework.stereotype.Component;

// "backgroundWorkChanged" goes to admins only: only they see Operations.
@Component
public class BackgroundWorkVisibility implements ClusterEventVisibility {

    @Override
    public boolean supports(String eventType) {
        return CategoryRecalculations.BACKGROUND_WORK_CHANGED.equals(eventType);
    }

    @Override
    public boolean isVisible(ClusterEvent event, NtrlocPrincipal principal) {
        return principal.isAdmin();
    }
}
