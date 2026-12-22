package org.ntrloc.graph.peering;

import java.util.List;


/** Reading the journal. */
public interface JournalStoreReader {

    /** What's been received about one foreign item, oldest first. Empty once reclaimed, but for the ProxyReclaimed. */
    List<JournalEntry> readOriginStream(ForeignOrigin origin);
}
