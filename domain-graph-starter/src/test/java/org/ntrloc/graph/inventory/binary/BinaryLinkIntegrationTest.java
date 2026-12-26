/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.binary.BinaryWriteService.LinkTo;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.ntrloc.graph.inventory.binary.TestBinaries.SEEDED;

/**
 * Binary links, written and read through the services, with the core link types: what each end may be, the link's
 * properties, and how many links each end may have.
 */
class BinaryLinkIntegrationTest extends AbstractIntegrationTest {

    /** Just enough of each format for content detection to recognize it. */
    private static final byte[] MP4 = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0x02, 0, 'i', 's', 'o', 'm', 'm', 'p', '4', '1'};
    private static final byte[] MP3 = {'I', 'D', '3', 4, 0, 0, 0, 0, 0, 0};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n',
            0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0};

    @Autowired private BinaryWriteService binaryWrite;
    @Autowired private BinaryReadService binaryRead;

    /** The format's header with something unique after it, so each test's content is its own. */
    private static ByteArrayInputStream content(byte[] header) {
        byte[] tail = UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[header.length + tail.length];
        System.arraycopy(header, 0, bytes, 0, header.length);
        System.arraycopy(tail, 0, bytes, header.length, tail.length);
        return new ByteArrayInputStream(bytes);
    }

    private UUID root(byte[] header) throws Exception {
        return binaryWrite.store(SEEDED, content(header));
    }

    private UUID madeFrom(UUID source, byte[] header) throws Exception {
        return binaryWrite.store(new BinaryProvenance.MadeBySystem("test tool", null, null, Map.of(), source), content(header));
    }

    private UUID text(String text) throws Exception {
        return binaryWrite.store(SEEDED, new ByteArrayInputStream((text + " " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void aVideosKeyframes_areSeenFromBothEnds_withTheLinksProperties() throws Exception {
        UUID video = root(MP4);
        UUID first = madeFrom(video, PNG);
        UUID second = madeFrom(video, PNG);

        binaryWrite.link(video, "keyframes", first, Map.of("offsetMs", 3937));
        binaryWrite.link(video, "keyframes", second, Map.of("offsetMs", 15349, "sceneScore", 0.8));

        assertThat(binaryRead.links(video, "keyframes"))
                .extracting(BinaryBinaryLinkRecord::otherBinaryId, BinaryBinaryLinkRecord::properties)
                .containsExactly(
                        tuple(first, Map.of("offsetMs", 3937)),
                        tuple(second, Map.of("offsetMs", 15349, "sceneScore", 0.8)));
        assertThat(binaryRead.links(second, "keyframeOf"))
                .extracting(BinaryBinaryLinkRecord::otherBinaryId, BinaryBinaryLinkRecord::properties)
                .containsExactly(tuple(video, Map.of("offsetMs", 15349, "sceneScore", 0.8)));
    }

    @Test
    void whatTheSystemMakes_isAlwaysItsOwnBinary_whileARootsBytesAreStoredOnce() throws Exception {
        UUID video = root(MP4);
        byte[] frame = content(PNG).readAllBytes();

        UUID once = binaryWrite.store(new BinaryProvenance.MadeBySystem("test tool", null, null, Map.of(), video), new ByteArrayInputStream(frame));
        UUID again = binaryWrite.store(new BinaryProvenance.MadeBySystem("test tool", null, null, Map.of(), video), new ByteArrayInputStream(frame));
        assertThat(again).isNotEqualTo(once);

        assertThat(binaryWrite.store(SEEDED, new ByteArrayInputStream(frame)))
                .isEqualTo(binaryWrite.store(SEEDED, new ByteArrayInputStream(frame)));
    }

    @Test
    void theOtherEnd_mustBeOfTheTypeOrTraitItsPerspectiveIsOn() throws Exception {
        UUID video = root(MP4);
        UUID audio = root(MP3);

        assertThatThrownBy(() -> binaryWrite.link(video, "keyframes", audio, Map.of("offsetMs", 0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'keyframes' links to a binary of 'raster', not 'audio'");
        assertThatThrownBy(() -> binaryWrite.link(audio, "keyframes", video, Map.of("offsetMs", 0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Binary type 'audio' has no perspective 'keyframes'");
    }

    @Test
    void aTraitsPerspective_isSeenByEveryTypeWithTheTrait() throws Exception {
        UUID video = root(MP4);
        UUID audio = root(MP3);
        UUID videoTranscript = text("what the video says");
        UUID audioTranscript = text("what the audio says");

        binaryWrite.link(video, "transcripts", videoTranscript, Map.of("language", "en"));
        binaryWrite.link(audio, "transcripts", audioTranscript, Map.of("language", "fr"));

        assertThat(binaryRead.links(audioTranscript, "transcriptOf")).extracting(BinaryBinaryLinkRecord::otherBinaryId).containsExactly(audio);
        assertThat(binaryRead.links(video, "transcripts")).extracting(BinaryBinaryLinkRecord::otherBinaryId).containsExactly(videoTranscript);
    }

    @Test
    void aConversion_staysInItsFamily() throws Exception {
        UUID image = root(PNG);
        UUID smaller = madeFrom(image, PNG);
        UUID video = madeFrom(image, MP4);

        binaryWrite.link(image, "imageConversions", smaller, Map.of());

        assertThat(binaryRead.links(smaller, "convertedFrom")).extracting(BinaryBinaryLinkRecord::otherBinaryId).containsExactly(image);
        assertThatThrownBy(() -> binaryWrite.link(image, "imageConversions", video, Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'imageConversions' links to a binary of 'image', not 'video'");
    }

    @Test
    void aLinksProperties_areKnown_ofTheirType_andThereWhenRequired() throws Exception {
        UUID video = root(MP4);
        UUID frame = madeFrom(video, PNG);

        assertThatThrownBy(() -> binaryWrite.link(video, "keyframes", frame, Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Link 'keyframes' needs property 'offsetMs'");
        assertThatThrownBy(() -> binaryWrite.link(video, "keyframes", frame, Map.of("offsetMs", "soon")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Property 'offsetMs' is INTEGER, not String");
        assertThatThrownBy(() -> binaryWrite.link(video, "keyframes", frame, Map.of("offsetMs", 0, "page", 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Link 'keyframes' has no property 'page'");
        assertThat(binaryRead.links(video, "keyframes")).isEmpty();
    }

    @Test
    void neitherEnd_mayHaveMoreLinksThanItsPerspectiveAllows() throws Exception {
        UUID video = root(MP4);
        UUID otherVideo = root(MP4);
        UUID frame = madeFrom(video, PNG);
        UUID otherFrame = madeFrom(video, PNG);
        binaryWrite.link(video, "keyframes", frame, Map.of("offsetMs", 0));
        binaryWrite.link(video, "posterFrame", frame, Map.of());

        assertThatThrownBy(() -> binaryWrite.link(otherVideo, "keyframes", frame, Map.of("offsetMs", 0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already has as many 'keyframeOf' links as it may (1)");
        assertThatThrownBy(() -> binaryWrite.link(video, "posterFrame", otherFrame, Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already has as many 'posterFrame' links as it may (1)");
    }

    @Test
    void aBinary_cantBeLinkedToItself() throws Exception {
        UUID image = root(PNG);

        assertThatThrownBy(() -> binaryWrite.link(image, "imageConversions", image, Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("can't be linked to itself");
    }

    @Test
    void replacingLinks_replacesThemAll_orNoneIfOneIsRefused() throws Exception {
        UUID video = root(MP4);
        UUID before = madeFrom(video, PNG);
        UUID after = madeFrom(video, PNG);
        UUID audio = root(MP3);
        binaryWrite.link(video, "keyframes", before, Map.of("offsetMs", 0));

        assertThatThrownBy(() -> binaryWrite.replaceLinks(video, "keyframes",
                List.of(new LinkTo(after, Map.of("offsetMs", 10)), new LinkTo(audio, Map.of("offsetMs", 20)))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(binaryRead.links(video, "keyframes")).extracting(BinaryBinaryLinkRecord::otherBinaryId).containsExactly(before);

        binaryWrite.replaceLinks(video, "keyframes", List.of(new LinkTo(after, Map.of("offsetMs", 10))));
        assertThat(binaryRead.links(video, "keyframes")).extracting(BinaryBinaryLinkRecord::otherBinaryId).containsExactly(after);
        assertThat(binaryRead.links(before, "keyframeOf")).isEmpty();
    }

    @Test
    void unlinking_removesTheLinkFromBothEnds() throws Exception {
        UUID audio = root(MP3);
        UUID transcript = text("spoken words");
        UUID link = binaryWrite.link(audio, "transcripts", transcript, Map.of("language", "en"));

        assertThat(binaryWrite.unlink(link)).isTrue();

        assertThat(binaryRead.links(audio, "transcripts")).isEmpty();
        assertThat(binaryRead.links(transcript, "transcriptOf")).isEmpty();
        assertThat(binaryWrite.unlink(link)).isFalse();
    }
}
