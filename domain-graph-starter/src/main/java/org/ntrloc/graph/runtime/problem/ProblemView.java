/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.problem;

import org.springframework.lang.Nullable;

/**
 * A problem as any screen can show it without knowing its kind: summary, one line of what's wrong, in plain terms;
 * detail, what it affects and what's known of the cause; link, a screen with more on the thing affected.
 */
public record ProblemView(String summary, @Nullable String detail, @Nullable ProblemLink link) {

    public ProblemView(String summary, @Nullable String detail) {
        this(summary, detail, null);
    }

    /** A screen of the admin UI, by its path there (e.g. "/peering"), and what the link says. */
    public record ProblemLink(String label, String path) {
    }
}
