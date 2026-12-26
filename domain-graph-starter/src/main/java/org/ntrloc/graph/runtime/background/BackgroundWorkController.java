/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.background;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * The Operations screen's Background work card, admins only: what the system is working on, and what it couldn't do, as
 * every area's BackgroundWorkSource reports it.
 */
@RestController
public class BackgroundWorkController {

    /**
     * Every area's background work.
     *
     * @param work the work, as each area reports it
     */
    public record BackgroundWork(List<BackgroundWorkStatus> work) {}

    private final List<BackgroundWorkSource> sources;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param sources every area's background work
     * @param principalResolver who is asking
     */
    public BackgroundWorkController(List<BackgroundWorkSource> sources, ExternalPrincipalResolver principalResolver) {
        this.sources = List.copyOf(sources);
        this.principalResolver = principalResolver;
    }

    @GetMapping("/api/admin/operations/background-work")
    BackgroundWork backgroundWork(Authentication authentication) {
        if (!principalResolver.resolve(authentication).isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can see background work");
        }
        return new BackgroundWork(sources.stream().flatMap(source -> source.backgroundWork().stream()).toList());
    }
}
