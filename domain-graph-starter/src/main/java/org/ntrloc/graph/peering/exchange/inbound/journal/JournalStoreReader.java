/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.ForeignOrigin;
import java.util.List;


/** Reading the journal. */
public interface JournalStoreReader {

    /**
     * What's been received about one foreign item, oldest first. Empty once reclaimed, but for the ProxyReclaimed.
     *
     * @param origin the foreign item
     * @return the entries
     */
    List<JournalEntry> readOriginStream(ForeignOrigin origin);
}
