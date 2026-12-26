/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.ForeignOrigin;
import java.util.UUID;

import org.ntrloc.graph.inventory.item.RegisterLinkEndpoint;

/**
 * A foreign link arrived: a link at its source between two items held here, at least one a copy. It's made here, of the
 * lent link type linkTypeId, between those items' proxies; endpoints in local terms. Lent link types carry no
 * properties yet, so neither does this.
 *
 * @param origin the link's origin
 * @param linkTypeId the lent link type
 * @param endpointA one end, in local terms
 * @param endpointB the other end, in local terms
 */
public record LinkReceived(ForeignOrigin origin, UUID linkTypeId, RegisterLinkEndpoint endpointA, RegisterLinkEndpoint endpointB)
        implements JournalEntry {
}
