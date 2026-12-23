/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** A binary link as seen from one end, through one perspective: the binary at the other end, and the link's properties by name. */
public record BinaryBinaryLinkRecord(UUID id, UUID otherBinaryId, Map<String, Object> properties, Instant createdAt) {

    public BinaryBinaryLinkRecord {
        properties = Map.copyOf(properties);
    }
}
