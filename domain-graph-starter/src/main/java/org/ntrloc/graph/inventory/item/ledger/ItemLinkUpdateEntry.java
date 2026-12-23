/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.UUID;

// properties is a diff keyed by property id, not name (see ItemCreateEntry): an absent key
// leaves that property unchanged, a null value clears it. No category facet -- categories only ever
// apply to items, never links (see docs/ntrloc-marker-admin-ui-design-notes.md, "Decision: categories
// apply to items only").
// conformance: where the write leaves the link's revision (docs/ntrloc-schema-evolution-plan.md decision 24).
public record ItemLinkUpdateEntry(UUID linkId, Map<UUID, Object> properties, @Nullable Conformance conformance) implements LedgerEntry {

    public ItemLinkUpdateEntry(UUID linkId, Map<UUID, Object> properties) {
        this(linkId, properties, null);
    }

    public ItemLinkUpdateEntry withConformance(Conformance newConformance) {
        return new ItemLinkUpdateEntry(linkId, properties, newConformance);
    }
}
