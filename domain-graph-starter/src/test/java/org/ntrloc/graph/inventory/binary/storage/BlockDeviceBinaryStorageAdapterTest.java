/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Where content is kept is keyed on sha256, md5 and length, as the database's uniqueness is; asserted directly, as no
 * real upload can collide.
 */
class BlockDeviceBinaryStorageAdapterTest {

    private BlockDeviceBinaryStorageAdapter adapter(Path tempDir) throws IOException {
        return new BlockDeviceBinaryStorageAdapter(new BinaryStorageAdapterConfiguration(tempDir.toString(), true));
    }

    @Test
    void permanentRelativePath_differsWhenOnlyLengthDiffers(@TempDir Path tempDir) throws IOException {
        var adapter = adapter(tempDir);

        Path first = adapter.permanentRelativePath("abcd1234", "md5hash", 100);
        Path second = adapter.permanentRelativePath("abcd1234", "md5hash", 200);

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void permanentRelativePath_isStableForTheSameInputs(@TempDir Path tempDir) throws IOException {
        var adapter = adapter(tempDir);

        Path first = adapter.permanentRelativePath("abcd1234", "md5hash", 100);
        Path second = adapter.permanentRelativePath("abcd1234", "md5hash", 100);

        assertThat(first).isEqualTo(second);
    }
}
