/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * A link created between two items: exactly two endpoints, as the register's links have. Links carry no categories.
 *
 * @param linkId the link
 * @param linkTypeId its type
 * @param endpointA one end
 * @param endpointB the other end
 * @param properties its values, by property id
 * @param conformance the link's revision as this create concludes it
 */
public record ItemLinkCreateEntry(UUID linkId, UUID linkTypeId, ItemLinkEndpoint endpointA, ItemLinkEndpoint endpointB,
                               Map<UUID, Object> properties, @Nullable Conformance conformance) implements LedgerEntry {

    /**
     * An entry not yet stamped with its conformance.
     *
     * @param linkId the link
     * @param linkTypeId its type
     * @param endpointA one end
     * @param endpointB the other end
     * @param properties its values, by property id
     */
    public ItemLinkCreateEntry(UUID linkId, UUID linkTypeId, ItemLinkEndpoint endpointA, ItemLinkEndpoint endpointB, Map<UUID, Object> properties) {
        this(linkId, linkTypeId, endpointA, endpointB, properties, null);
    }

    /**
     * The same entry, stamped with its conformance.
     *
     * @param newConformance the conformance
     * @return the entry
     */
    public ItemLinkCreateEntry withConformance(Conformance newConformance) {
        return new ItemLinkCreateEntry(linkId, linkTypeId, endpointA, endpointB, properties, newConformance);
    }
}
