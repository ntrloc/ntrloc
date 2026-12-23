/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.graph.inventory.binary.TestBinaries.SEEDED;

// Covers BinaryStore.updateMetadata -- the diff/replace write (design-notes section
// 10's "trigger 3") -- on its own: the core has no caller of it that runs tools (metadata extraction is a
// module's, such as the DAM's).
class BinaryStoreUpdateMetadataIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private BinaryStore binaryStore;

    @Autowired
    private BinaryWriteService binaryWrite;

    private UUID storeBinary() {
        byte[] content = ("update-metadata test " + UUID.randomUUID()).getBytes();
        try {
            return binaryWrite.store(SEEDED, new ByteArrayInputStream(content));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void updateMetadata_firstExtraction_setsExtractedAndDerivedWithoutTouchingTheWriteOnceColumns() {
        UUID id = storeBinary();
        var before = binaryStore.getBinary(id).orElseThrow();

        binaryStore.updateMetadata(id, Map.of(),
                Map.of("colorspace", "sRGB"),
                Map.of("location", Map.of("latitude", 1.0, "longitude", 2.0)));

        var after = binaryStore.getBinary(id).orElseThrow();
        assertThat(after.length()).isEqualTo(before.length());
        assertThat(after.sha256()).isEqualTo(before.sha256());
        assertThat(after.metadata()).containsKey("hash");
        @SuppressWarnings("unchecked")
        var extracted = (Map<String, Object>) after.metadata().get("extracted");
        assertThat(extracted).containsEntry("colorspace", "sRGB");
    }

    @Test
    void updateMetadata_calledAgain_replacesRatherThanMergesTheExtractedSubtree() {
        UUID id = storeBinary();
        binaryStore.updateMetadata(id, Map.of(), Map.of("colorspaceOld", "sRGB"), Map.of());

        binaryStore.updateMetadata(id, Map.of(), Map.of("colorspaceNew", "CMYK"), Map.of());

        var property = binaryStore.getBinary(id).orElseThrow();
        @SuppressWarnings("unchecked")
        var extracted = (Map<String, Object>) property.metadata().get("extracted");
        // A shallow jsonb merge (the old delegate's own SQL) would have left both keys present --
        // this is exactly the behavior that made re-extraction unable to actually drop fields.
        assertThat(extracted).containsOnlyKeys("colorspaceNew");
    }

    @Test
    void updateMetadata_forAnUnknownBinaryId_isANoOp() {
        // No exception is the assertion -- the register_binary row simply doesn't exist.
        binaryStore.updateMetadata(UUID.randomUUID(), Map.of(), Map.of("x", "y"), Map.of());
    }
}
