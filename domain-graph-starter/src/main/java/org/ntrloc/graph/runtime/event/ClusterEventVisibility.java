/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.event;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;

/** Restricts an event type to some principals. A type with no visibility bean is seen by everyone. */
public interface ClusterEventVisibility {

    boolean supports(String eventType);

    boolean isVisible(ClusterEvent event, NtrlocPrincipal principal);
}
