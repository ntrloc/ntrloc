/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;


import java.io.IOException;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Reads the binary register and content. Internal to the binary subsystem: callers use {@link BinaryReadService}. */
public interface BinaryStoreReader {

    Optional<BinaryRecord> getBinary(UUID id);

    Map<UUID, BinaryRecord> getBinaries(Collection<UUID> ids);

    Optional<BinaryContentStream> retrieve(UUID id) throws IOException;

    /** The binary's known properties, keyed by property id; empty if there's no such binary. */
    Map<UUID, Object> knownProperties(UUID binaryId);
}
