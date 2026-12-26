/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * properties is a diff keyed by property id, not name (see ItemCreateEntry): an absent key leaves that property
 * unchanged, a null value clears it. No category facet -- categories only ever apply to items, never links.
 * conformance: where the write leaves the link's revision.
 *
 * @param linkId the link
 * @param properties the diff, by property id
 * @param conformance where the write leaves the link's revision
 */
public record ItemLinkUpdateEntry(UUID linkId, Map<UUID, Object> properties, @Nullable Conformance conformance) implements LedgerEntry {

    /**
     * An entry not yet stamped with its conformance.
     *
     * @param linkId the link
     * @param properties the diff, by property id
     */
    public ItemLinkUpdateEntry(UUID linkId, Map<UUID, Object> properties) {
        this(linkId, properties, null);
    }

    /**
     * The same entry, stamped with its conformance.
     *
     * @param newConformance the conformance
     * @return the entry
     */
    public ItemLinkUpdateEntry withConformance(Conformance newConformance) {
        return new ItemLinkUpdateEntry(linkId, properties, newConformance);
    }
}
