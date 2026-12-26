/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Standalone, symmetric peer of ItemMutation (Section 6) -- never nested under either connected item's own mutation.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ItemLinkCreateMutation.class, name = "CREATE"),
        @JsonSubTypes.Type(value = ItemLinkUpdateMutation.class, name = "UPDATE"),
        @JsonSubTypes.Type(value = ItemLinkDeleteMutation.class, name = "DELETE")
})
public sealed interface ItemLinkMutation permits ItemLinkCreateMutation, ItemLinkUpdateMutation, ItemLinkDeleteMutation {
}
