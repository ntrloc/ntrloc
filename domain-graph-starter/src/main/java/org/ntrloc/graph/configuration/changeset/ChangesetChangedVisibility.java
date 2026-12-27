/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.runtime.event.ClusterEvent;
import org.ntrloc.graph.runtime.event.ClusterEventVisibility;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.stereotype.Component;

/** "changesetChanged" (ChangesetService) goes to admins only: changesets are theirs. */
@Component
public class ChangesetChangedVisibility implements ClusterEventVisibility {

    /** Creates the visibility rule. */
    public ChangesetChangedVisibility() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @Override
    public boolean supports(String eventType) {
        return ChangesetService.CHANGESET_CHANGED.equals(eventType);
    }

    @Override
    public boolean isVisible(ClusterEvent event, NtrlocPrincipal principal) {
        return principal.isAdmin();
    }
}
