/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.ForeignOrigin;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * What a domain received from a peer about one foreign item, as the journal records it. The journal is stored by the
 * peering implementation (JournalStoreReader / JournalStoreWriter; PeeringJournalStore's journal_entry). The journal is to proxies what the ledger is to local items, except that it's purgeable:
 * a proxy is a borrowed copy, and when it's reclaimed (or released) its received data goes with it.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ProxyReceived.class, name = "PROXY_RECEIVED"),
        @JsonSubTypes.Type(value = ProxyUpdated.class, name = "PROXY_UPDATED"),
        @JsonSubTypes.Type(value = ProxyReclaimed.class, name = "PROXY_RECLAIMED"),
        @JsonSubTypes.Type(value = ProxyReleased.class, name = "PROXY_RELEASED"),
        @JsonSubTypes.Type(value = LinkReceived.class, name = "LINK_RECEIVED"),
        @JsonSubTypes.Type(value = LinkRemoved.class, name = "LINK_REMOVED"),
        @JsonSubTypes.Type(value = BinaryLinkReceived.class, name = "BINARY_LINK_RECEIVED"),
        @JsonSubTypes.Type(value = BinaryLinkRemoved.class, name = "BINARY_LINK_REMOVED")
})
public sealed interface JournalEntry permits ProxyReceived, ProxyUpdated, ProxyReclaimed, ProxyReleased, LinkReceived, LinkRemoved,
        BinaryLinkReceived, BinaryLinkRemoved {
    /**
     * The foreign thing the entry is about.
     *
     * @return its origin
     */
    ForeignOrigin origin();
}
