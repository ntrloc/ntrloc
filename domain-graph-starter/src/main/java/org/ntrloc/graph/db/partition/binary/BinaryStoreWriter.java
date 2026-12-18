package org.ntrloc.graph.db.partition.binary;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** Writes binary content and its metadata. Internal to the binary subsystem: callers use {@link BinaryWriteService}. */
interface BinaryStoreWriter {

    /**
     * Stores content and returns its binary's id. A root's content stored before is the binary already stored, keeping
     * its type and provenance; anything else is a new binary, with the binary type {@code binaryTypeOf} gives for its
     * detected mime type, and this provenance.
     */
    UUID store(BinaryProvenance provenance, InputStream content, Function<String, UUID> binaryTypeOf) throws IOException;

    /** Replaces what extraction observed: known properties (keyed by property id), and the extracted and derived documents. */
    void updateMetadata(UUID binaryContentId, Map<UUID, Object> known, Map<String, Object> extracted, Map<String, Object> derived);

    /** Locks these binaries until the caller's transaction ends, so link limits are checked and kept together. */
    void lock(Collection<UUID> binaryIds);
}
