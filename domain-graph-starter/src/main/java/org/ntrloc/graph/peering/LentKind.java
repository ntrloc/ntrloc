package org.ntrloc.graph.peering;

/**
 * How a lent item type is held here (design summary §11.12), which decides where its items are read and searched.
 * A type with no origin is local. Materialized proxies (copies held here, read here) aren't built yet.
 */
public enum LentKind {

    /** Its items arrive as empty proxies, ids only: they're linked to here, and read and searched at the source. */
    PLACEHOLDER,

    /** Its items are never held here, only its definition: they're read and searched at the source. */
    REFERENCED
}
