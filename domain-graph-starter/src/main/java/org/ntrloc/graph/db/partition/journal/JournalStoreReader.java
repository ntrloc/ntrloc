package org.ntrloc.graph.db.partition.journal;

import java.util.List;

import org.ntrloc.graph.peering.ForeignOrigin;

/** Reading the journal. */
public interface JournalStoreReader {

    /** What's been received about one foreign item, oldest first. Empty once reclaimed, but for the ProxyReclaimed. */
    List<JournalEntry> readOriginStream(ForeignOrigin origin);
}
