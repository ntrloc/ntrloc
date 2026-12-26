/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.event;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Every ClusterEventVisibility bean: a type with none is visible to everyone; one with several must satisfy them all.
 */
@Component
public class ClusterEventVisibilityRegistry {

    private final List<ClusterEventVisibility> predicates;

    /**
     * Creates the registry.
     *
     * @param predicates the visibility rules
     */
    public ClusterEventVisibilityRegistry(List<ClusterEventVisibility> predicates) {
        this.predicates = predicates;
    }

    /**
     * Whether a user may see an event: every rule about its type must agree.
     *
     * @param event the event
     * @param principal the user
     * @return whether they may
     */
    public boolean isVisible(ClusterEvent event, NtrlocPrincipal principal) {
        return predicates.stream()
                .filter(predicate -> predicate.supports(event.type()))
                .allMatch(predicate -> predicate.isVisible(event, principal));
    }
}
