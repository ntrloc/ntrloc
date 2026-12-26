/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** A change to an item: create, update or delete. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ItemCreateMutation.class, name = "CREATE"),
        @JsonSubTypes.Type(value = ItemUpdateMutation.class, name = "UPDATE"),
        @JsonSubTypes.Type(value = ItemDeleteMutation.class, name = "DELETE")
})
public sealed interface ItemMutation permits ItemCreateMutation, ItemUpdateMutation, ItemDeleteMutation {
}
