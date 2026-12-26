/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.graph.inventory.binary.Mp4Bytes.file;
import static org.ntrloc.graph.inventory.binary.Mp4Bytes.ftyp;
import static org.ntrloc.graph.inventory.binary.Mp4Bytes.mdat;
import static org.ntrloc.graph.inventory.binary.Mp4Bytes.moov;

/**
 * The MP4 family by its first bytes alone, as BinaryStore detects every upload: Tika's signatures plus
 * custom-mimetypes.xml's.
 */
class ContentTypeDetectorTest {

    private final ContentTypeDetector detector = new ContentTypeDetector();

    private String detect(byte[] content) {
        int length = Math.min(content.length, ContentTypeDetector.HEAD_BYTES);
        return detector.detect(Arrays.copyOf(content, length), length);
    }

    @Test
    void anMp4WithAVideoTrack_isVideoMp4_whateverItsGenericBrand() {
        for (String brand : new String[]{"isom", "iso2", "mp41", "mp42", "avc1", "dash"}) {
            assertThat(detect(file(ftyp(brand, "isom", "mp41"), moov("vide", "soun"), mdat(1000))))
                    .as(brand).isEqualTo("video/mp4");
        }
    }

    @Test
    void anMp4WithOnlySound_isAudioMp4_evenUnderABrandTikaTakesForVideo() {
        assertThat(detect(file(ftyp("isom", "isom", "iso2", "mp41"), moov("soun"), mdat(1000)))).isEqualTo("audio/mp4");
        assertThat(detect(file(ftyp("mp42", "mp42", "isom"), moov("soun"), mdat(1000)))).isEqualTo("audio/mp4");
    }

    @Test
    void anMp4WhoseIndexIsBeyondWhatDetectionSees_isTakenAsVideo() {
        byte[] content = file(ftyp("isom", "isom", "mp41"), mdat(ContentTypeDetector.HEAD_BYTES * 2), moov("soun"));

        assertThat(detect(content)).isEqualTo("video/mp4");
    }

    @Test
    void tikasOwnMp4FamilySignatures_stillDecide() {
        assertThat(detect(file(ftyp("M4A ", "M4A ", "isom"), moov("soun"), mdat(1000)))).isEqualTo("audio/mp4");
        assertThat(detect(file(ftyp("qt  ", "qt  "), moov("vide", "soun"), mdat(1000)))).isEqualTo("video/quicktime");
    }

    @Test
    void otherContent_isDetectedFromItsFirstBytesToo() {
        byte[] png = HexFormat.of().parseHex("89504e470d0a1a0a0000000d49484452");

        assertThat(detect(png)).isEqualTo("image/png");
        assertThat(detect("plain words".getBytes())).isEqualTo("text/plain");
    }
}
