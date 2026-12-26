/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** One change in the ledger: to an item, an item link or an item–binary link. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ItemCreateEntry.class, name = "ITEM_CREATE"),
        @JsonSubTypes.Type(value = ItemUpdateEntry.class, name = "ITEM_UPDATE"),
        @JsonSubTypes.Type(value = ItemDeleteEntry.class, name = "ITEM_DELETE"),
        @JsonSubTypes.Type(value = ItemLinkCreateEntry.class, name = "ITEM_LINK_CREATE"),
        @JsonSubTypes.Type(value = ItemLinkUpdateEntry.class, name = "ITEM_LINK_UPDATE"),
        @JsonSubTypes.Type(value = ItemLinkDeleteEntry.class, name = "ITEM_LINK_DELETE"),
        @JsonSubTypes.Type(value = BinaryLinkCreateEntry.class, name = "BINARY_LINK_CREATE"),
        @JsonSubTypes.Type(value = BinaryLinkUpdateEntry.class, name = "BINARY_LINK_UPDATE"),
        @JsonSubTypes.Type(value = BinaryLinkDeleteEntry.class, name = "BINARY_LINK_DELETE")
})
public sealed interface LedgerEntry
        permits ItemCreateEntry, ItemUpdateEntry, ItemDeleteEntry,
                ItemLinkCreateEntry, ItemLinkUpdateEntry, ItemLinkDeleteEntry,
                BinaryLinkCreateEntry, BinaryLinkUpdateEntry, BinaryLinkDeleteEntry {
}
