/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changelog;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;

/** How long the live changelog keeps entries, set on the Operations screen; admins only. */
@RestController
@RequestMapping("/api/admin/operations")
public class ChangeLogRetentionController {

    /**
     * retentionDays: null keeps everything. entries/oldest: what the log holds now.
     *
     * @param retentionDays the days to keep entries; null keeps everything
     * @param entries how many entries the log holds
     * @param oldest when the oldest was made
     */
    public record ChangeLogView(Integer retentionDays, long entries, OffsetDateTime oldest) {}

    /**
     * New retention settings.
     *
     * @param retentionDays the days to keep entries; null keeps everything
     */
    public record ChangeLogSettings(Integer retentionDays) {}

    private final ChangeLogRetention retention;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param retention the retention
     * @param principalResolver who is asking
     */
    public ChangeLogRetentionController(ChangeLogRetention retention, ExternalPrincipalResolver principalResolver) {
        this.retention = retention;
        this.principalResolver = principalResolver;
    }

    @GetMapping("/changelog")
    ChangeLogView changeLog(Authentication authentication) {
        requireAdmin(authentication);
        return view();
    }

    /** Saving prunes at once, so the screen shows the new retention's effect; after that, hourly. */
    @PutMapping("/changelog")
    ChangeLogView setChangeLog(@RequestBody ChangeLogSettings body, Authentication authentication) {
        requireAdmin(authentication);
        try {
            retention.setRetentionDays(body.retentionDays());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        retention.prune();
        return view();
    }

    private ChangeLogView view() {
        var size = retention.size();
        return new ChangeLogView(retention.retentionDays().orElse(null), size.entries(), size.oldest());
    }

    private void requireAdmin(Authentication authentication) {
        if (!principalResolver.resolve(authentication).isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can manage operations");
        }
    }
}
