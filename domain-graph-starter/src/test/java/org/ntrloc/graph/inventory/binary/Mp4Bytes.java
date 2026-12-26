/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * The bytes of a minimal ISO base media (MP4/QuickTime) file, box by box: just the structure content detection looks at
 * (the "ftyp" box's brands; each track's handler, inside "moov"), no playable media.
 */
final class Mp4Bytes {

    private Mp4Bytes() {
    }

    static byte[] box(String type, byte[]... payload) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (byte[] p : payload) body.writeBytes(p);
        return ByteBuffer.allocate(8 + body.size()).putInt(8 + body.size())
                .put(type.getBytes(StandardCharsets.US_ASCII)).put(body.toByteArray()).array();
    }

    static byte[] ftyp(String majorBrand, String... compatibleBrands) {
        StringBuilder brands = new StringBuilder(majorBrand);
        for (String b : compatibleBrands) brands.append(b);
        byte[] text = brands.toString().getBytes(StandardCharsets.US_ASCII);
        return box("ftyp", ByteBuffer.allocate(text.length + 4).put(text, 0, 4).putInt(512)
                .put(text, 4, text.length - 4).array());
    }

    /** A track whose media is of this handler type: "vide" (video) or "soun" (sound). */
    static byte[] trak(String handler) {
        byte[] hdlr = box("hdlr", ByteBuffer.allocate(25).putInt(0).putInt(0)
                .put(handler.getBytes(StandardCharsets.US_ASCII)).put(new byte[13]).array());
        return box("trak", box("mdia", hdlr));
    }

    static byte[] moov(String... handlers) {
        byte[][] tracks = new byte[handlers.length][];
        for (int i = 0; i < handlers.length; i++) tracks[i] = trak(handlers[i]);
        return box("moov", tracks);
    }

    /** Media data: n bytes of stand-in samples. */
    static byte[] mdat(int n) {
        return box("mdat", new byte[n]);
    }

    static byte[] file(byte[]... boxes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] b : boxes) out.writeBytes(b);
        return out.toByteArray();
    }
}
