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

    /**
     * Opens a writer for new content.
     *
     * @return the writer
     * @throws IOException when it can't be opened
     */
    HashingBinaryDataWriter openWriter() throws IOException;

    /**
     * Finishes writing and keeps the content.
     *
     * @param writer the writer
     * @return the content's hashes and length
     * @throws IOException when it can't be kept
     */
    BinaryContentInfo close(HashingBinaryDataWriter writer) throws IOException;

    /**
     * Opens kept content for reading.
     *
     * @param sha256Hash its SHA-256
     * @param md5Hash its MD5
     * @param length its length
     * @return the bytes
     * @throws IOException when they can't be read
     */
    InputStream openReader(String sha256Hash, String md5Hash, long length) throws IOException;

    /**
     * Throws away what a writer wrote.
     *
     * @param writer the writer
     */
    void abandon(HashingBinaryDataWriter writer);
}
