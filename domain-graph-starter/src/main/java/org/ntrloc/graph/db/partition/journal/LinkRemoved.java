package org.ntrloc.graph.db.partition.journal;

import org.ntrloc.graph.peering.ForeignOrigin;

// A received link goes (§9.9): its source removed it, or an item at one of its ends went (reclaimed, withdrawn or
// released). What was received about it is purged, leaving this.
public record LinkRemoved(ForeignOrigin origin) implements JournalEntry {
}
