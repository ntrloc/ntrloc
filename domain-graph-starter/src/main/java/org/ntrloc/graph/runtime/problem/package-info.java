/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * Operational problems (docs/ntrloc-operational-problems-design.md §2): anything the server can't do that needs an
 * admin, shown in one place, the Operations screen. "Problem" is a general contract ({@link
 * org.ntrloc.graph.runtime.problem.OperationalProblem}); problems themselves are strongly typed, each area defining its own
 * closed set of kinds and reporting them through an {@link org.ntrloc.graph.runtime.problem.OperationalProblems} bean, worked
 * out from its own state rather than stored.
 */
package org.ntrloc.graph.runtime.problem;
