package org.ntrloc.graph.db.partition.binary;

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
) {}
