/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.storage;

import java.io.IOException;
import java.io.InputStream;

/**
 * Where content's bytes are kept: written once as they stream in (hashed on the way), read back as a stream. An adapter
 * only keeps bytes -- what they are (their mime type) is decided by BinaryStore as they pass, so close() leaves it
 * unset and an adapter needn't be able to read back what it wrote to say.
 */
public interface BinaryStorageAdapter {

    HashingBinaryDataWriter openWriter() throws IOException;

    BinaryContentInfo close(HashingBinaryDataWriter writer) throws IOException;

    InputStream openReader(String sha256Hash, String md5Hash, long length) throws IOException;

    void abandon(HashingBinaryDataWriter writer);
}
