/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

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

    /** What storing content quietly found: the binary, whether it's new, and whether it was described already. */
    record Stored(UUID id, boolean fresh, boolean described) {}

    /**
     * As store, but announces nothing (no BinaryContentEvent): content whose description comes with it, received from a
     * peer (materialized-proxies-design §9.10), isn't extracted again.
     */
    Stored storeQuietly(BinaryProvenance provenance, InputStream content, Function<String, UUID> binaryTypeOf) throws IOException;

    /** The binary received from that source with that id there (marked so in its provenance), if one is stored. */
    java.util.Optional<UUID> received(String source, String originBinaryId);

    /** The root binary with this content, if one is stored. */
    java.util.Optional<UUID> rootWithContent(String sha256, String md5, long length);

    /** Replaces what extraction observed: known properties (keyed by property id), and the extracted and derived documents. */
    void updateMetadata(UUID binaryContentId, Map<UUID, Object> known, Map<String, Object> extracted, Map<String, Object> derived);

    /** Locks these binaries until the caller's transaction ends, so link limits are checked and kept together. */
    void lock(Collection<UUID> binaryIds);
}
