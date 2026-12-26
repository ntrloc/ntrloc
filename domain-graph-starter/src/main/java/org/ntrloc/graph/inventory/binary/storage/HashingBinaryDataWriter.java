/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.storage;

import java.io.IOException;
import java.io.OutputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Writes content, hashing it on the way. */
public class HashingBinaryDataWriter {

    private final String id;
    private final OutputStream hashingOutputStream;
    /**
     * Fields only because close() reads them after streaming: one writer per upload, never shared across threads, so
     * S9428's concern (a digest shared between callers) doesn't apply.
     */
    @SuppressWarnings("java:S9428")
    private final MessageDigest sha256Digest;
    @SuppressWarnings("java:S9428")
    private final MessageDigest md5Digest;

    /**
     * Creates the writer.
     *
     * @param id the writer's id
     * @param outputStream where the bytes go
     * @throws NoSuchAlgorithmException when a hash isn't available
     */
    @SuppressWarnings("java:S4790")
    public HashingBinaryDataWriter(String id, OutputStream outputStream) throws NoSuchAlgorithmException {
        this.id = id;
        sha256Digest = MessageDigest.getInstance("SHA-256");
        DigestOutputStream sha256Stream = new DigestOutputStream(outputStream, sha256Digest);
        md5Digest = MessageDigest.getInstance("MD5");
        this.hashingOutputStream = new DigestOutputStream(sha256Stream, md5Digest);
    }

    /**
     * Writes bytes.
     *
     * @param data the bytes
     * @throws IOException when they can't be written
     */
    public void write(byte[] data) throws IOException {
        hashingOutputStream.write(data);
    }

    /**
     * The writer's id.
     *
     * @return the id
     */
    public String getId() {
        return id;
    }

    /**
     * Finishes writing.
     *
     * @return the content's hashes
     * @throws IOException when it can't be finished
     */
    public BinaryContentInfo close() throws IOException {
        hashingOutputStream.flush();
        hashingOutputStream.close();
        return new BinaryContentInfo(hex(sha256Digest), hex(md5Digest));
    }

    private String hex(MessageDigest digest) {
        return HexFormat.of().formatHex(digest.digest());
    }
}
