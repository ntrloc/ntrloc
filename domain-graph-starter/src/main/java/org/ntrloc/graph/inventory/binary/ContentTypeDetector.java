/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.apache.tika.Tika;
import org.apache.tika.mime.MimeTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;

// What content is, from its first bytes: Tika's magic-number detection, which never reads past the start of a file.
// BinaryStore keeps that much of each upload as it streams past (HEAD_BYTES) and asks here once it's all stored, so
// detection needs nothing from where the bytes end up -- a local disk, S3 or anything else a storage adapter writes to.
// Without a file name to go on (stored content has none), the bytes alone decide.
//
// Tika's own signatures are extended by custom-mimetypes.xml, at the root of the classpath, where Tika 3 looks for it:
// MP4 video and audio under the generic ISO base media brands (isom, mp42, ...) rather than QuickTime.
final class ContentTypeDetector {

    private static final Logger LOG = LoggerFactory.getLogger(ContentTypeDetector.class);

    // How much of the content Tika's signatures can look at: the furthest any of them reaches, custom ones included.
    static final int HEAD_BYTES = MimeTypes.getDefaultMimeTypes().getMinLength();

    private final Tika tika = new Tika();

    // The content's mime type, from up to its first HEAD_BYTES bytes (head[0..length)); null if detection fails.
    String detect(byte[] head, int length) {
        try {
            return tika.detect(new ByteArrayInputStream(head, 0, length));
        } catch (IOException | RuntimeException e) {
            LOG.warn("Mime type detection failed", e);
            return null;
        }
    }
}
