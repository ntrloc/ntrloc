/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record BinaryRecord(
        UUID id,
        String sha256,
        String md5,
        String mimeType,
        UUID binaryTypeId,
        long length,
        Map<String, Object> metadata,
        BinaryProvenance provenance,
        Instant createdAt
) {

    /** The metadata group of what extraction read off the content; a binary type can't declare a property by this name. */
    public static final String EXTRACTED = "extracted";
    /** The metadata group of what extraction worked out from that. */
    public static final String CALCULATED = "calculated";
}
