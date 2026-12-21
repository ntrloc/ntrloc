package org.ntrloc.graph.problems;

import org.ntrloc.graph.events.ClusterEvent;
import org.ntrloc.graph.events.ClusterEventBroadcaster;
import org.ntrloc.graph.events.ClusterEventVisibility;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.springframework.stereotype.Component;

/**
 * Tells open screens that problems may have changed: an area calls {@link #publish()} whenever the state its problems
 * are worked out from changes, and every node's connected admins refetch. Only admins see it, as only they see
 * Operations.
 */
@Component
public class ProblemsChanged implements ClusterEventVisibility {

    public static final String EVENT = "operationalProblemsChanged";

    private final ClusterEventBroadcaster events;

    public ProblemsChanged(ClusterEventBroadcaster events) {
        this.events = events;
    }

    public void publish() {
        events.publish(EVENT, "");
    }

    @Override
    public boolean supports(String eventType) {
        return EVENT.equals(eventType);
    }

    @Override
    public boolean isVisible(ClusterEvent event, NtrlocPrincipal principal) {
        return principal.isAdmin();
    }
}
