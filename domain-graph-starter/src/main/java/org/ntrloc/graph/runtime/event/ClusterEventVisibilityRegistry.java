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

    public ClusterEventVisibilityRegistry(List<ClusterEventVisibility> predicates) {
        this.predicates = predicates;
    }

    public boolean isVisible(ClusterEvent event, NtrlocPrincipal principal) {
        return predicates.stream()
                .filter(predicate -> predicate.supports(event.type()))
                .allMatch(predicate -> predicate.isVisible(event, principal));
    }
}
