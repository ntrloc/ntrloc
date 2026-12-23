/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reads the binary link register. Internal to the binary subsystem: callers use {@link BinaryReadService}. */
interface BinaryBinaryLinkStoreReader {

    /** A link as seen from one end: the binary at the other end, and the link's properties by property id. */
    record StoredLink(UUID id, UUID otherBinaryId, Map<UUID, Object> properties, Instant createdAt) {}

    /** The links this binary sees through this perspective (of this link type), oldest first. */
    List<StoredLink> links(UUID binaryId, UUID perspectiveId, UUID linkTypeId);

    /** How many links this binary sees through this perspective. */
    int count(UUID binaryId, UUID perspectiveId);

    /**
     * The binaries reached from this one through binary links, at any depth, in either direction, passing only through
     * binaries made from another (never into another original).
     */
    java.util.Set<UUID> reachable(UUID rootId);
}
