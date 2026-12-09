package org.ntrloc.graph.projection;

/**
 * Marks a projected item as a proxy for an item held in another domain, and says whether its data was looked up
 * there for this projection -- or as an item reached there through a proxy's link, never held here. Absent on local
 * items.
 */
public record ProjectedProxy(Status status) {

    public enum Status {
        /** Looked up at its source; its properties and display label are the source's. */
        RESOLVED,
        /** Its source was asked but couldn't answer for it (down, no longer related, or the item is gone there). */
        UNAVAILABLE,
        /** Not looked up: nothing here can resolve proxies, or not for this caller yet. */
        NOT_RESOLVED,
        /** Not held here at all: reached at the source through a proxy's link (§11.10). Its id is the source's. */
        REACHED
    }

    public static final ProjectedProxy RESOLVED = new ProjectedProxy(Status.RESOLVED);
    public static final ProjectedProxy UNAVAILABLE = new ProjectedProxy(Status.UNAVAILABLE);
    public static final ProjectedProxy NOT_RESOLVED = new ProjectedProxy(Status.NOT_RESOLVED);
    public static final ProjectedProxy REACHED = new ProjectedProxy(Status.REACHED);
}
