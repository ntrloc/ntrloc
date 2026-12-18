package org.ntrloc.graph.db.partition.binary.event;

// Implemented by beans that need to react to binary content changes -- a module's, such as one that extracts
// metadata with tools of its own; the core runs none. Actual registration happens via Spring's @EventListener on the
// implementing method, same pattern as SchemaChangeListener/RegisterStore.
public interface BinaryContentListener {

    void onBinaryContentEvent(BinaryContentEvent event);
}
