/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.background;

import java.util.List;

/** An area's background work as it stands, for the Background work card: each area answers for its own. */
public interface BackgroundWorkSource {

    /**
     * The area's background work now.
     *
     * @return the work under way or that couldn't be done; empty when there's none
     */
    List<BackgroundWorkStatus> backgroundWork();
}
