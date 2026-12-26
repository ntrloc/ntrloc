/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.problem;

import java.time.Instant;

/**
 * Operations' own kind: an area couldn't say what its problems are (it threw while working them out). Shown in its
 * place, so a broken area is a problem too, not a missing one, and the other areas' problems still show.
 *
 * @param area the area's id
 * @param areaLabel the area as an admin knows it
 * @param error what went wrong
 * @param since when it was first seen
 */
public record AreaFailed(String area, String areaLabel, String error, Instant since) implements OperationalProblem {

    static final String OPERATIONS = "operations";

    @Override
    public String key() {
        return OperationalProblem.key(OPERATIONS, kind(), area);
    }

    @Override
    public String kind() {
        return "areaFailed";
    }

    @Override
    public ProblemView view() {
        return new ProblemView("Couldn't check " + areaLabel + " for problems", error);
    }
}
