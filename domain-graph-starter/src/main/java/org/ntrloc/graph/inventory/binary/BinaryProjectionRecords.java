/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What {@link BinaryQueryExecutor} projects: binaries and links by id, with no names resolved. */
public record BinaryProjectionRecords(List<BinaryProjectionRecord> binaries, long total) {

    public BinaryProjectionRecords {
        binaries = List.copyOf(binaries);
    }

    /**
     * One binary: its known properties by property id, and the links followed from it, by the name of the link level
     * that followed them.
     */
    public record BinaryProjectionRecord(UUID binaryId, UUID binaryTypeId, Map<UUID, Object> properties,
                                  Map<String, List<BinaryLinkProjectionRecord>> links) {}

    /** One link: its properties by property id, and the binary at its other end. */
    public record BinaryLinkProjectionRecord(UUID linkId, UUID linkTypeId, Map<UUID, Object> properties, Instant createdAt,
                                      BinaryProjectionRecord target) {}
}
