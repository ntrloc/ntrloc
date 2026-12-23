/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.problem;

/** Something an admin can do about a problem: id, as the area knows it; label, the button; explanation, what it does. */
public record ProblemAction(String id, String label, String explanation) {
}
