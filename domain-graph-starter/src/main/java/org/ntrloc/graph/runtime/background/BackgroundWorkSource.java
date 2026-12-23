/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.background;

import java.util.List;

/** An area's background work as it stands, for the Background work card: each area answers for its own. */
public interface BackgroundWorkSource {

    List<BackgroundWorkStatus> backgroundWork();
}
