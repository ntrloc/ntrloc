/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** A change to an item–binary link (docs/ntrloc-binary-space-plan.md §5.3): a peer of item and item link mutations. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = BinaryLinkCreateMutation.class, name = "CREATE"),
        @JsonSubTypes.Type(value = BinaryLinkUpdateMutation.class, name = "UPDATE"),
        @JsonSubTypes.Type(value = BinaryLinkDeleteMutation.class, name = "DELETE")
})
public sealed interface BinaryLinkMutation permits BinaryLinkCreateMutation, BinaryLinkUpdateMutation, BinaryLinkDeleteMutation {
}
