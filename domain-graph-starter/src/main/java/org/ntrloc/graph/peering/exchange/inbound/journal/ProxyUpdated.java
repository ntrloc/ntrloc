/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.ForeignOrigin;
import java.util.Map;


/**
 * New values for some of a proxy's properties, as its origin sent them. A diff, keyed by local property id.
 *
 * @param origin the foreign item
 * @param properties the new values, by local property id
 */
public record ProxyUpdated(ForeignOrigin origin, Map<java.util.UUID, Object> properties) implements JournalEntry {
    /** Treats unset values as none. */
    public ProxyUpdated {
        if (properties == null) properties = Map.of();
    }
}
