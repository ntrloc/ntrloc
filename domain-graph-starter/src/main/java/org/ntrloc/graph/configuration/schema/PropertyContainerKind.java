/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema;

/**
 * What directly owns a property or a property group: an item type, a trait, an item link type, a binary link type, or
 * another property group. Exactly one at a time (see the parent columns on schema_property/schema_property_group).
 */
public enum PropertyContainerKind {
    /** An item type. */
    ITEM,

    /** A trait. */
    TRAIT,

    /** An item link type. */
    ITEM_LINK,

    /** A binary link type. */
    BINARY_LINK,

    /** A property group. */
    GROUP
}
