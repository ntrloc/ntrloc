/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.problem;

import org.springframework.lang.Nullable;

/**
 * A problem as any screen can show it without knowing its kind.
 *
 * @param summary one line of what's wrong, in plain terms
 * @param detail what it affects and what's known of the cause
 * @param link a screen with more on the thing affected
 */
public record ProblemView(String summary, @Nullable String detail, @Nullable ProblemLink link) {

    /**
     * A view with no link.
     *
     * @param summary one line of what's wrong, in plain terms
     * @param detail what it affects and what's known of the cause
     */
    public ProblemView(String summary, @Nullable String detail) {
        this(summary, detail, null);
    }

    /**
     * A screen of the admin UI, by its path there (e.g. "/peering"), and what the link says.
     *
     * @param label what the link says
     * @param path the screen's path in the admin UI
     */
    public record ProblemLink(String label, String path) {
    }
}
