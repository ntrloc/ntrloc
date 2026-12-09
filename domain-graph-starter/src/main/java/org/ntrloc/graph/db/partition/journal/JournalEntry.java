package org.ntrloc.graph.db.partition.journal;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.ntrloc.graph.peering.ForeignOrigin;

/**
 * What a domain received from a peer about one foreign item, as the journal records it. The journal is stored by the
 * peering implementation (JournalStoreReader / JournalStoreWriter; ntrloc-peering's journal_entry). The journal is to proxies what the ledger is to local items, except that it's purgeable:
 * a proxy is a borrowed copy, and when it's reclaimed (or released) its received data goes with it.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ProxyReceived.class, name = "PROXY_RECEIVED"),
        @JsonSubTypes.Type(value = ProxyUpdated.class, name = "PROXY_UPDATED"),
        @JsonSubTypes.Type(value = ProxyReclaimed.class, name = "PROXY_RECLAIMED"),
        @JsonSubTypes.Type(value = ProxyReleased.class, name = "PROXY_RELEASED")
})
public sealed interface JournalEntry permits ProxyReceived, ProxyUpdated, ProxyReclaimed, ProxyReleased {
    ForeignOrigin origin();
}
