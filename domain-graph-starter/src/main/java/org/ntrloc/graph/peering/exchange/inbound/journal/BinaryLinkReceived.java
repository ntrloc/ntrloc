/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.ForeignOrigin;
import java.util.UUID;


/**
 * A copy's binary arrived: the source's link from the item to it, made here between the item's proxy and the binary as
 * received, through the lent type's binary link perspectiveId. Binary link properties aren't sent yet.
 *
 * @param origin the binary link's origin
 * @param linkTypeId the lent type's binary link type
 * @param perspectiveId the binary link perspective
 * @param itemId the copy's proxy
 * @param binaryId the binary
 */
public record BinaryLinkReceived(ForeignOrigin origin, UUID linkTypeId, UUID perspectiveId, UUID itemId, UUID binaryId) implements JournalEntry {
}
