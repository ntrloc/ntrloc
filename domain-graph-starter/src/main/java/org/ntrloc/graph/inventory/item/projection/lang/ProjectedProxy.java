/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

/**
 * Marks a projected item as a proxy for an item held in another domain, and says whether its data was looked up
 * there for this projection -- or as an item reached there through a proxy's link, never held here. Absent on local
 * items.
 *
 * @param status whether it was looked up
 */
public record ProjectedProxy(Status status) {

    /** Whether a proxy was looked up. */
    public enum Status {
        /** Looked up at its source; its properties and display label are the source's. */
        RESOLVED,
        /** Its source was asked but couldn't answer for it (down, no longer related, or the item is gone there). */
        UNAVAILABLE,
        /** Not looked up: nothing here can resolve proxies, or not for this caller yet. */
        NOT_RESOLVED,
        /**  Not held here at all: reached at the source through a proxy's link. Its id is the source's. */
        REACHED,
        /** A copy held here (its type is materialized): its values are as its source last sent them, read here. */
        HELD
    }

    public static final ProjectedProxy RESOLVED = new ProjectedProxy(Status.RESOLVED);
    public static final ProjectedProxy UNAVAILABLE = new ProjectedProxy(Status.UNAVAILABLE);
    public static final ProjectedProxy NOT_RESOLVED = new ProjectedProxy(Status.NOT_RESOLVED);
    public static final ProjectedProxy REACHED = new ProjectedProxy(Status.REACHED);
    public static final ProjectedProxy HELD = new ProjectedProxy(Status.HELD);
}
