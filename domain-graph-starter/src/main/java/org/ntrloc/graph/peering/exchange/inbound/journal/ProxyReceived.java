/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.ForeignOrigin;
import java.util.Map;
import java.util.UUID;


/**
 * A foreign item arrived: its local proxy is made, of the lent item type itemTypeId. properties is keyed by the lent
 * type's local property ids, as ledger entries are; empty for an empty proxy.
 */
public record ProxyReceived(ForeignOrigin origin, UUID itemTypeId, Map<UUID, Object> properties) implements JournalEntry {
    public ProxyReceived {
        if (properties == null) properties = Map.of();
    }
}
