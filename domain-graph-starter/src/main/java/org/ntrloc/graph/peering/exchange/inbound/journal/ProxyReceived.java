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
 *
 * @param origin the foreign item
 * @param itemTypeId the lent item type
 * @param properties its values, by local property id
 */
public record ProxyReceived(ForeignOrigin origin, UUID itemTypeId, Map<UUID, Object> properties) implements JournalEntry {
    /** Treats unset values as none. */
    public ProxyReceived {
        if (properties == null) properties = Map.of();
    }
}
