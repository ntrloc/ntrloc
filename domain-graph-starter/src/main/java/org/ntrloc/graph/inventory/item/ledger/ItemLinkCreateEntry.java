/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.UUID;

// properties is keyed by property id, not name (see ItemCreateEntry). Exactly two endpoints --
// a List here would let an invalid arity (0, 1, 3+) compile; the register model is binary
// (register_item_item_link_perspective's own read-side join assumes exactly two sides per link).
// No category facet -- categories only ever apply to items, never links (see
// docs/ntrloc-marker-admin-ui-design-notes.md, "Decision: categories apply to items only").
// conformance: the link's revision as this create concludes it (docs/ntrloc-schema-evolution-plan.md decision 24).
public record ItemLinkCreateEntry(UUID linkId, UUID linkTypeId, ItemLinkEndpoint endpointA, ItemLinkEndpoint endpointB,
                               Map<UUID, Object> properties, @Nullable Conformance conformance) implements LedgerEntry {

    public ItemLinkCreateEntry(UUID linkId, UUID linkTypeId, ItemLinkEndpoint endpointA, ItemLinkEndpoint endpointB, Map<UUID, Object> properties) {
        this(linkId, linkTypeId, endpointA, endpointB, properties, null);
    }

    public ItemLinkCreateEntry withConformance(Conformance newConformance) {
        return new ItemLinkCreateEntry(linkId, linkTypeId, endpointA, endpointB, properties, newConformance);
    }
}
