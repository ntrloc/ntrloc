/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.problem;

import java.util.List;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;

/**
 * An area that can have problems, as a bean: Operations asks every one. Problems are worked out from the area's own
 * durable state when asked, never stored as problems, so one can't outlive its cause and every node gives the same
 * answer. When that state changes, the area calls {@link ProblemsChanged#publish()} so open screens refresh.
 *
 * @param <P> the area's own kinds: a sealed interface extending {@link OperationalProblem}
 */
public interface OperationalProblems<P extends OperationalProblem> {

    /**
     * The area's id, prefixing its kinds on the wire: "peering".
     *
     * @return the id
     */
    String area();

    /**
     * The area as an admin knows it: "Peering".
     *
     * @return the label
     */
    String label();

    /**
     * Its problems now. One that follows from another of its own (a peer paused, so also unreachable) is left out.
     *
     * @return the problems
     */
    List<P> current();

    /**
     * Does an action an admin chose. Called only with a problem that's still current and an action it has now: Operations
     * checks both first, so this does the action, nothing more.
     *
     * @param problem the problem
     * @param actionId the action
     * @param by the admin who chose it
     */
    void act(P problem, String actionId, NtrlocPrincipal by);
}
