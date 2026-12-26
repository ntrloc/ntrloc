/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.Map;
import java.util.UUID;

/**
 * A new item–binary link: the item holds the binary through its link type's perspective. properties is keyed by
 * property id, as an item link's are.
 *
 * @param linkId the link
 * @param linkTypeId its type
 * @param perspectiveId the perspective the item holds the binary through
 * @param itemId the item
 * @param binaryId the binary
 * @param properties the link's properties, by property id
 */
public record BinaryLinkCreateEntry(UUID linkId, UUID linkTypeId, UUID perspectiveId, UUID itemId, UUID binaryId,
                                    Map<UUID, Object> properties) implements LedgerEntry {
    /** Treats unset properties as none. */
    public BinaryLinkCreateEntry {
        properties = properties == null ? Map.of() : properties;
    }
}
