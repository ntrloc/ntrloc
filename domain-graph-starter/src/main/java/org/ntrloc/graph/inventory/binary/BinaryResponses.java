/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * A binary's content as an HTTP response. Content never changes, so its sha256 is its ETag; but who may read it can, so
 * the browser keeps it privately and asks again every time ({@code no-cache}), getting 304 while it's unchanged and allowed.
 * <p>
 * One byte range is served as 206 (seeking in a video, resuming a download). Several ranges, a range that can't be read,
 * or an If-Range other than the ETag get the whole content; a range starting past the end gets 416.
 */
public final class BinaryResponses {

    private BinaryResponses() {
    }

    /**
     * A binary's content as an HTTP response, honouring the request's conditional and range headers.
     *
     * @param content the content
     * @param request the request's headers
     * @return the response
     * @throws IOException when the content can't be read
     */
    public static ResponseEntity<?> content(BinaryContentStream content, HttpHeaders request) throws IOException {
        var info = content.info();
        String etag = "\"" + info.sha256() + "\"";
        if (etag.equals(request.getFirst(HttpHeaders.IF_NONE_MATCH))) {
            content.stream().close();
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).build();
        }
        MediaType type = MediaType.parseMediaType(info.mimeType() != null ? info.mimeType() : "application/octet-stream");
        long length = info.length();
        HttpRange range = range(request, etag);
        if (range == null) {
            return ResponseEntity.ok().eTag(etag).contentType(type).contentLength(length)
                    .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                    .cacheControl(CacheControl.noCache().cachePrivate())
                    .body(new InputStreamResource(content.stream()));
        }
        long start = range.getRangeStart(length);
        if (start >= length) {
            content.stream().close();
            return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE).eTag(etag)
                    .header(HttpHeaders.CONTENT_RANGE, "bytes */" + length).build();
        }
        long end = range.getRangeEnd(length);
        InputStream stream = content.stream();
        stream.skipNBytes(start);
        return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT).eTag(etag).contentType(type).contentLength(end - start + 1)
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header(HttpHeaders.CONTENT_RANGE, "bytes %d-%d/%d".formatted(start, end, length))
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(new InputStreamResource(new Limited(stream, end - start + 1)));
    }

    // The one range asked for, or null for the whole content.
    private static @Nullable HttpRange range(HttpHeaders request, String etag) {
        String header = request.getFirst(HttpHeaders.RANGE);
        if (header == null) return null;
        String ifRange = request.getFirst(HttpHeaders.IF_RANGE);
        if (ifRange != null && !ifRange.equals(etag)) return null;
        try {
            List<HttpRange> ranges = HttpRange.parseRanges(header);
            return ranges.size() == 1 ? ranges.getFirst() : null;
        } catch (IllegalArgumentException unreadable) {
            return null;
        }
    }

    /** At most {@code remaining} bytes of the stream. */
    private static final class Limited extends FilterInputStream {

        private long remaining;

        Limited(InputStream in, long remaining) {
            super(in);
            this.remaining = remaining;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) return -1;
            int b = super.read();
            if (b >= 0) remaining--;
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (remaining <= 0) return -1;
            int read = super.read(buffer, offset, (int) Math.min(length, remaining));
            if (read > 0) remaining -= read;
            return read;
        }

        @Override
        public long skip(long n) throws IOException {
            long skipped = super.skip(Math.min(n, remaining));
            remaining -= skipped;
            return skipped;
        }

        @Override
        public int available() throws IOException {
            return (int) Math.min(super.available(), remaining);
        }
    }
}
