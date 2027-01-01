/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Something worked out about an item rather than read from it, named by the client in a projection's aggregates; each
 * type takes only its own arguments.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = GroupedLinkCountSpec.class,       name = "GROUPED_LINK_COUNT"),
    @JsonSubTypes.Type(value = GroupedBinaryLinkCountSpec.class, name = "GROUPED_BINARY_LINK_COUNT")
})
public sealed interface AggregateSpec permits GroupedLinkCountSpec, GroupedBinaryLinkCountSpec {}
