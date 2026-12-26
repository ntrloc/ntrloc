/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.problem;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Something the server can't do that needs an admin, while it's true. The general contract every kind meets: an area
 * defines its kinds as records under a sealed interface of its own extending this one, with the fields each kind needs
 * (the relationship, the item, how many changes are waiting), and reports them through its {@link
 * OperationalProblems}. Their record components are sent to the screen as the kind's own fields.
 */
public interface OperationalProblem {

    /**
     * Stable identity while the problem lasts: the same problem worked out again has the same key. Build it with
     * {@link #key(String, String, Object...)}.
     *
     * @return the key
     */
    String key();

    /**
     * The kind within its area, e.g. "messageRefused"; on the wire, area and kind: "peering.messageRefused".
     *
     * @return the kind
     */
    String kind();

    /**
     * When it started.
     *
     * @return the time
     */
    Instant since();

    /**
     * What an admin can do about it now; often nothing.
     *
     * @return the actions
     */
    default List<ProblemAction> actions() {
        return List.of();
    }

    /**
     * What any screen can show without knowing the kind, produced from the kind's own fields.
     *
     * @return the view
     */
    ProblemView view();

    /**
     * How much it asks of an admin: an alert, something wrong; or a notice, something to know that's as it should be
     * (a peer down for maintenance, say). Alerts unless the kind says otherwise.
     *
     * @return the severity
     */
    default Severity severity() {
        return Severity.ALERT;
    }

    /** How much a problem asks of an admin. */
    enum Severity {
        /** Something wrong. */
        ALERT,

        /** Something to know that's as it should be. */
        NOTICE
    }

    /**
     * A key: area, kind, and what the problem is about, e.g. {@code peering.messageRefused:<relationship id>}.
     *
     * @param area the area's id
     * @param kind the kind
     * @param about what the problem is about, joined with colons
     * @return the key
     */
    static String key(String area, String kind, Object... about) {
        String base = area + "." + kind;
        return about.length == 0 ? base : base + ":" + Arrays.stream(about).map(String::valueOf).collect(Collectors.joining(":"));
    }
}
