/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.storage;

/** What storing content found: its hashes and length; its mime type, once BinaryStore has decided it. */
public class BinaryContentInfo {

    private String sha256Hash;
    private String md5Hash;
    private String mimeType;
    private Long length;

    /**
     * Creates the info.
     *
     * @param sha256Hash the content's SHA-256
     * @param md5Hash its MD5
     */
    public BinaryContentInfo(String sha256Hash, String md5Hash) {
        this.sha256Hash = sha256Hash;
        this.md5Hash = md5Hash;
    }

    /**
     * The content's SHA-256.
     *
     * @return the hash
     */
    public String getSha256Hash() { return sha256Hash; }
    /**
     * Sets the content's SHA-256.
     *
     * @param sha256Hash the hash
     */
    public void setSha256Hash(String sha256Hash) { this.sha256Hash = sha256Hash; }

    /**
     * The content's MD5.
     *
     * @return the hash
     */
    public String getMd5Hash() { return md5Hash; }
    /**
     * Sets the content's MD5.
     *
     * @param md5Hash the hash
     */
    public void setMd5Hash(String md5Hash) { this.md5Hash = md5Hash; }

    /**
     * The content's mime type.
     *
     * @return the mime type
     */
    public String getMimeType() { return mimeType; }
    /**
     * Sets the content's mime type.
     *
     * @param mimeType the mime type
     */
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }

    /**
     * The content's length.
     *
     * @return the length
     */
    public Long getLength() { return length; }
    /**
     * Sets the content's length.
     *
     * @param length the length
     */
    public void setLength(Long length) { this.length = length; }
}
