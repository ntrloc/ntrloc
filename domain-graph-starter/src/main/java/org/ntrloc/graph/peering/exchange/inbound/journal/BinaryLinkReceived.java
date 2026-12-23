/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.ForeignOrigin;
import java.util.UUID;


// A copy's binary arrived (materialized-proxies-design §9.10): the source's link from the item to it, made here between
// the item's proxy and the binary as received, through the lent type's binary link perspectiveId. Binary link
// properties aren't sent yet.
public record BinaryLinkReceived(ForeignOrigin origin, UUID linkTypeId, UUID perspectiveId, UUID itemId, UUID binaryId) implements JournalEntry {
}
