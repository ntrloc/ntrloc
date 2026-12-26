/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.graph.inventory.binary.TestBinaries.SEEDED;

/**
 * Discovered binary properties are counted on the binaries, per binary type: a path is listed for a type while some
 * binary of that type holds it, from when the binary is stored or its metadata extracted, with no item involved.
 */
class DiscoveredBinaryPropertiesIntegrationTest extends AbstractIntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n',
            0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0};

    @Autowired private BinaryWriteService binaryWrite;
    @Autowired private BinaryReadService binaryRead;

    @Test
    void aStoredBinarysOwnFields_areListedForItsType() throws Exception {
        storeImage();

        assertThat(paths()).contains("length", "mimeType", "hash.sha256", "hash.md5");
    }

    @Test
    void anExtractedPath_isListedWhileSomeBinaryOfTheTypeHoldsIt_withTheTypeFirstSeen() throws Exception {
        String key = unique("colorspace");
        UUID first = storeImage();
        UUID second = storeImage();

        binaryWrite.writeProperties(first, Map.of(), Map.of("exif", Map.of(key, "sRGB")), Map.of());
        binaryWrite.writeProperties(second, Map.of(), Map.of("exif", Map.of(key, 7)), Map.of());
        assertThat(binaryRead.discoveredProperties("raster"))
                .contains(new DiscoveredBinaryProperty("extracted.exif." + key, PropertyType.STRING));

        binaryWrite.writeProperties(first, Map.of(), Map.of(), Map.of());
        assertThat(paths()).as("the second still holds it").contains("extracted.exif." + key);

        binaryWrite.writeProperties(second, Map.of(), Map.of(), Map.of());
        assertThat(paths()).doesNotContain("extracted.exif." + key);
    }

    @Test
    void numbersAndBooleans_haveTheirTypes_whileListsAndNullsAreLeftOut() throws Exception {
        String key = unique("shot");
        Map<String, Object> extracted = new HashMap<>();
        extracted.put(key, Map.of("iso", 400, "aperture", 2.8, "flash", true, "keywords", List.of("a", "b")));
        extracted.put(key + "_empty", null);
        UUID image = storeImage();

        binaryWrite.writeProperties(image, Map.of(), extracted, Map.of());

        assertThat(binaryRead.discoveredProperties("raster")).contains(
                new DiscoveredBinaryProperty("extracted." + key + ".iso", PropertyType.INTEGER),
                new DiscoveredBinaryProperty("extracted." + key + ".aperture", PropertyType.DECIMAL),
                new DiscoveredBinaryProperty("extracted." + key + ".flash", PropertyType.BOOLEAN));
        assertThat(paths()).doesNotContain("extracted." + key + ".keywords", "extracted." + key + "_empty");
    }

    @Test
    void theSameContentStoredAgain_isCountedOnce() throws Exception {
        String key = unique("once");
        byte[] content = image();
        UUID first = binaryWrite.store(SEEDED, new ByteArrayInputStream(content));
        binaryWrite.writeProperties(first, Map.of(), Map.of(key, "x"), Map.of());

        assertThat(binaryWrite.store(SEEDED, new ByteArrayInputStream(content))).isEqualTo(first);
        binaryWrite.writeProperties(first, Map.of(), Map.of(), Map.of());

        assertThat(paths()).doesNotContain("extracted." + key);
    }

    private List<String> paths() {
        return binaryRead.discoveredProperties("raster").stream().map(DiscoveredBinaryProperty::path).toList();
    }

    private UUID storeImage() throws Exception {
        return binaryWrite.store(SEEDED, new ByteArrayInputStream(image()));
    }

    private static byte[] image() {
        byte[] tail = UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8);
        byte[] bytes = Arrays.copyOf(PNG, PNG.length + tail.length);
        System.arraycopy(tail, 0, bytes, PNG.length, tail.length);
        return bytes;
    }

    private static String unique(String name) {
        return name + "_" + UUID.randomUUID().toString().replace("-", "");
    }
}
