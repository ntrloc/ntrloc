/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.lang;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * A test of an item's property values and states, and in a search, its links (LinkPredicate): a transition's guard, or a
 * search's filter.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = AndPredicate.class,                name = "AND"),
    @JsonSubTypes.Type(value = OrPredicate.class,                 name = "OR"),
    @JsonSubTypes.Type(value = NotPredicate.class,                name = "NOT"),
    @JsonSubTypes.Type(value = PropertyExistencePredicate.class,  name = "PROPERTY_EXISTS"),
    @JsonSubTypes.Type(value = PropertyValuePredicate.class,      name = "PROPERTY_VALUE"),
    @JsonSubTypes.Type(value = StateValuePredicate.class,         name = "STATE_VALUE"),
    @JsonSubTypes.Type(value = LinkPredicate.class,               name = "LINK"),
    @JsonSubTypes.Type(value = LinkedItemPredicate.class,         name = "LINKED_ITEM")
})
public sealed interface Predicate permits AndPredicate, OrPredicate, NotPredicate, PropertyExistencePredicate, PropertyValuePredicate, StateValuePredicate,
        LinkPredicate, LinkedItemPredicate {}
