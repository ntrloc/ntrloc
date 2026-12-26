/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.problem;

/**
 * Something an admin can do about a problem.
 *
 * @param id the action, as the area knows it
 * @param label what the button says
 * @param explanation what it does
 */
public record ProblemAction(String id, String label, String explanation) {
}
