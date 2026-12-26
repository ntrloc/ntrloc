/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.event;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Set;

/** The UIs' SSE stream of change signals, filtered per connection to the event types it asks for (?types=). */
@RestController
public class ClusterEventController {

    private final ClusterEventBroadcaster broadcaster;
    private final ClusterEventVisibilityRegistry visibilityRegistry;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param broadcaster the events
     * @param visibilityRegistry which events a user may see
     * @param principalResolver who is asking
     */
    public ClusterEventController(ClusterEventBroadcaster broadcaster, ClusterEventVisibilityRegistry visibilityRegistry,
                                   ExternalPrincipalResolver principalResolver) {
        this.broadcaster = broadcaster;
        this.visibilityRegistry = visibilityRegistry;
        this.principalResolver = principalResolver;
    }

    @GetMapping(value = "/api/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter events(@RequestParam List<String> types, Authentication authentication) {
        Set<String> requestedTypes = Set.copyOf(types);
        NtrlocPrincipal principal = principalResolver.resolve(authentication);
        return broadcaster.register(event -> requestedTypes.contains(event.type())
                && visibilityRegistry.isVisible(event, principal));
    }
}
