/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.Map;
import java.util.UUID;

/**
 * A change to an item–binary link's properties, as a diff keyed by property id (a null value clears one).
 *
 * @param linkId the link
 * @param properties the diff, by property id
 */
public record BinaryLinkUpdateEntry(UUID linkId, Map<UUID, Object> properties) implements LedgerEntry {
    /** Treats unset properties as none. */
    public BinaryLinkUpdateEntry {
        properties = properties == null ? Map.of() : properties;
    }
}
