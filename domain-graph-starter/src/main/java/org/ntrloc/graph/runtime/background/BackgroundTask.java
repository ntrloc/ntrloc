/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.background;

/**
 * Work the system does on its own, a batch at a time, by whichever node is free (docs/ntrloc-changesets-plan.md
 * steps 5.6 and 5.7). BackgroundWorker runs tasks in their @Order: a lower one first, and a later one only while
 * every earlier one has nothing to do. A batch commits in workOneBatch; the worker then tells admins it moved.
 */
public interface BackgroundTask {

    /** Works one batch; false when there was nothing to do. */
    boolean workOneBatch();
}
