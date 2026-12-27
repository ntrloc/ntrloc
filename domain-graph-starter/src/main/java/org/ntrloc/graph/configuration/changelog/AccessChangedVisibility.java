/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changelog;

import org.ntrloc.graph.runtime.event.ClusterEvent;
import org.ntrloc.graph.runtime.event.ClusterEventVisibility;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.stereotype.Component;

/**
 * "accessChanged" (ChangeLog) goes to admins only: only they see Access, and only they work with a draft's live
 * changes.
 */
@Component
public class AccessChangedVisibility implements ClusterEventVisibility {

    /** Creates the visibility rule. */
    public AccessChangedVisibility() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @Override
    public boolean supports(String eventType) {
        return ChangeLog.ACCESS_CHANGED.equals(eventType);
    }

    @Override
    public boolean isVisible(ClusterEvent event, NtrlocPrincipal principal) {
        return principal.isAdmin();
    }
}
