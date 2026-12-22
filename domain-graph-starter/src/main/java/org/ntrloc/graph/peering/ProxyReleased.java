package org.ntrloc.graph.peering;


// This domain gave the item back: the relationship it came over ended, so the proxy is gone and the journal entries
// that carried its data are purged. The counterpart of ProxyReclaimed, where the origin takes it back; like that, this
// is all that remains, and it carries no data.
public record ProxyReleased(ForeignOrigin origin) implements JournalEntry {
}
