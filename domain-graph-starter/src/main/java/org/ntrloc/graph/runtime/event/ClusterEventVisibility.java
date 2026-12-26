/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.event;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;

/** Restricts an event type to some principals. A type with no visibility bean is seen by everyone. */
public interface ClusterEventVisibility {

    /**
     * Whether this rule is about this event type.
     *
     * @param eventType the event's type
     * @return whether it is
     */
    boolean supports(String eventType);

    /**
     * Whether a user may see an event.
     *
     * @param event the event
     * @param principal the user
     * @return whether they may
     */
    boolean isVisible(ClusterEvent event, NtrlocPrincipal principal);
}
