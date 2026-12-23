/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering;

/**
 * How a lent item type is held here (design summary §11.12), which decides where its items are read and searched.
 * A type with no origin is local.
 */
public enum LentKind {

    /** Its items arrive as empty proxies, ids only: they're linked to here, and read and searched at the source. */
    PLACEHOLDER,

    /** Its items are never held here, only its definition: they're read and searched at the source. */
    REFERENCED,

    /**
     * Its items arrive with their values, as copies held here and kept current by their source: read and searched here,
     * never written here. Only a peering implementation able to hold copies lends a type this way; the starter accepts
     * values for a proxy (ProxyReceiver) only when its type is held as MATERIALIZED.
     */
    MATERIALIZED
}
