/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Writes the binary link register. Internal to the binary subsystem: callers use {@link BinaryWriteService}. */
interface BinaryBinaryLinkStoreWriter {

    /** One end of a link: a binary, and the perspective it sees the link through. */
    record End(UUID binaryId, UUID perspectiveId) {}

    /** Inserts a link of this type between these ends, with its properties by property id; returns its id. */
    UUID insert(UUID linkTypeId, List<End> ends, Map<UUID, Object> properties);

    /** Removes the link; whether there was one. */
    boolean delete(UUID linkId);

    /** Removes every link this binary sees through this perspective. */
    void deleteLinks(UUID binaryId, UUID perspectiveId);
}
