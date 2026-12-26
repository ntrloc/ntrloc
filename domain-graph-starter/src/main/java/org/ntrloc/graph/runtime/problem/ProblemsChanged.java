/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.problem;

import org.ntrloc.graph.runtime.event.ClusterEvent;
import org.ntrloc.graph.runtime.event.ClusterEventBroadcaster;
import org.ntrloc.graph.runtime.event.ClusterEventVisibility;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.stereotype.Component;

/**
 * Tells open screens that problems may have changed: an area calls {@link #publish()} whenever the state its problems
 * are worked out from changes, and every node's connected admins refetch. Only admins see it, as only they see
 * Operations.
 */
@Component
public class ProblemsChanged implements ClusterEventVisibility {

    /** The event's type. */
    public static final String EVENT = "operationalProblemsChanged";

    private final ClusterEventBroadcaster events;

    /**
     * Creates the publisher.
     *
     * @param events sends the event
     */
    public ProblemsChanged(ClusterEventBroadcaster events) {
        this.events = events;
    }

    /** Tells open screens that problems may have changed. */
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
