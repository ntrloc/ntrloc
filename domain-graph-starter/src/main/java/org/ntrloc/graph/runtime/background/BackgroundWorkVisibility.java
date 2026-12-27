/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.background;

import org.ntrloc.graph.configuration.access.category.CategoryRecalculations;
import org.ntrloc.graph.runtime.event.ClusterEvent;
import org.ntrloc.graph.runtime.event.ClusterEventVisibility;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.stereotype.Component;

/** "backgroundWorkChanged" goes to admins only: only they see Operations. */
@Component
public class BackgroundWorkVisibility implements ClusterEventVisibility {

    /** Creates the visibility rule. */
    public BackgroundWorkVisibility() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @Override
    public boolean supports(String eventType) {
        return CategoryRecalculations.BACKGROUND_WORK_CHANGED.equals(eventType);
    }

    @Override
    public boolean isVisible(ClusterEvent event, NtrlocPrincipal principal) {
        return principal.isAdmin();
    }
}
