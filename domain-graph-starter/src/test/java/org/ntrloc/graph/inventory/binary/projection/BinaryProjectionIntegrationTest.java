/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.projection;

import org.ntrloc.graph.inventory.binary.BinaryProvenance;
import org.ntrloc.graph.inventory.binary.BinaryReadService;
import org.ntrloc.graph.inventory.binary.BinaryWriteService;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.lang.AndPredicate;
import org.ntrloc.graph.inventory.lang.Operator;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.ntrloc.graph.inventory.binary.TestBinaries.SEEDED;

/**
 * Binary projections through BinaryReadService: rooted at a binary type or trait, limited to the scope they're given,
 * filtered, sorted and paged on known properties, with controls at each link level.
 */
class BinaryProjectionIntegrationTest extends AbstractIntegrationTest {


    /** Just enough of each format for content detection to recognize it. */
    private static final byte[] MP4 = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0x02, 0, 'i', 's', 'o', 'm', 'm', 'p', '4', '1'};
    private static final byte[] MP3 = {'I', 'D', '3', 4, 0, 0, 0, 0, 0, 0};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n',
            0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0};

    @Autowired private BinaryWriteService binaryWrite;
    @Autowired private BinaryReadService binaryRead;
    @Autowired private UserStore userStore;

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

    private UUID image(int width) throws Exception {
        UUID image = root(PNG);
        binaryWrite.writeProperties(image, Map.of("width", width, "height", 600), Map.of(), Map.of());
        return image;
    }

    private UUID keyframe(UUID video, int offsetMs) throws Exception {
        UUID frame = binaryWrite.store(new BinaryProvenance.MadeBySystem("ffmpeg", "7.1", "keyframes", Map.of(), video), content(PNG));
        binaryWrite.link(video, "keyframes", frame, Map.of("offsetMs", offsetMs));
        return frame;
    }

    private static BinaryProjectionSpec images(PropertyValuePredicate filter, String sortField, String direction, Integer limit) {
        return new BinaryProjectionSpec("image", null, null, filter, sortField, direction, null, limit, Map.of());
    }

    private static BinaryProjectionSpec withLinks(String type, Map<String, BinaryBinaryLinkProjectionSpec> links) {
        return new BinaryProjectionSpec(type, null, null, null, null, null, null, null, links);
    }

    private static BinaryBinaryLinkProjectionSpec keyframes(AndPredicate filter, String direction, Integer limit,
                                                      Map<String, BinaryBinaryLinkProjectionSpec> links) {
        return new BinaryBinaryLinkProjectionSpec(filter, "offsetMs", direction, limit, null, links);
    }

    private static List<Object> offsets(ProjectedBinary video) {
        return video.links().get("keyframes").stream().map(link -> link.properties().get("offsetMs")).toList();
    }

    @Test
    void onlyBinariesInScope_ofTheTypeAndItsSubtypes_areReturned_withTheirOwnFacts() throws Exception {
        UUID inScope = image(800);
        UUID outOfScope = image(800);
        UUID video = root(MP4);

        BinaryProjectionResult result = binaryRead.project(Set.of(inScope, video), BinaryProjectionSpec.ofType("image"));

        assertThat(result.totalCount()).isEqualTo(1);
        ProjectedBinary image = result.binaries().getFirst();
        assertThat(image.binaryId()).isEqualTo(inScope).isNotEqualTo(outOfScope);
        assertThat(image.binaryType()).isEqualTo("raster");
        assertThat(image.mimeType()).isEqualTo("image/png");
        assertThat(image.hash().sha256()).hasSize(64);
        assertThat(image.hash().md5()).hasSize(32);
        assertThat(image.url()).as("set by what holds it, not Binary Read").isNull();
        assertThat(image.properties()).containsOnly(Map.entry("width", 800), Map.entry("height", 600));
        assertThat(image.provenance()).isEqualTo(new ProjectedBinaryProvenance("SYSTEM", null, null, "test fixture", null, null, null, null));
    }

    @Test
    void aPersonsUpload_saysWhoUploadedIt_forWhatComposesTheProjectionToName() throws Exception {
        UUID alice = userStore.findUserByEmail("alice@example.com").orElseThrow().id();
        UUID upload = binaryWrite.store(BinaryProvenance.uploadedBy(alice), content(PNG));

        ProjectedBinary image = binaryRead.project(Set.of(upload), BinaryProjectionSpec.ofType("image")).binaries().getFirst();

        assertThat(image.provenance()).isEqualTo(new ProjectedBinaryProvenance("PERSON", alice, null, null, null, null, null, null));
    }

    @Test
    void filtersAndSorts_compareKnownPropertiesAsTheirType() throws Exception {
        UUID narrow = image(900);
        UUID wide = image(1000);
        UUID widest = image(2000);
        Set<UUID> scope = Set.of(narrow, wide, widest);

        BinaryProjectionResult result = binaryRead.project(scope,
                images(new PropertyValuePredicate("width", Operator.GREATER_THAN, "950"), "width", "DESC", 1));

        assertThat(result.totalCount()).isEqualTo(2);
        assertThat(result.binaries()).extracting(ProjectedBinary::binaryId).containsExactly(widest);
    }

    @Test
    void aTraitRoot_coversEveryTypeWithTheTrait() throws Exception {
        UUID image = root(PNG);
        UUID video = root(MP4);
        UUID audio = root(MP3);

        BinaryProjectionResult result = binaryRead.project(Set.of(image, video, audio),
                new BinaryProjectionSpec(null, "dimensions", null, null, null, null, null, null, Map.of()));

        assertThat(result.binaries()).extracting(ProjectedBinary::binaryId).containsExactlyInAnyOrder(image, video);
    }

    @Test
    void eachLinkLevel_hasItsOwnFilterSortAndLimit() throws Exception {
        UUID video = root(MP4);
        keyframe(video, 30000);
        keyframe(video, 12000);
        keyframe(video, 3000);
        keyframe(video, 15000);
        AndPredicate between10And20Seconds = new AndPredicate(List.of(
                new PropertyValuePredicate("offsetMs", Operator.GREATER_THAN_OR_EQUAL, "10000"),
                new PropertyValuePredicate("offsetMs", Operator.LESS_THAN_OR_EQUAL, "20000")));

        ProjectedBinary inRange = binaryRead.project(Set.of(video),
                withLinks("video", Map.of("keyframes", keyframes(between10And20Seconds, "ASC", null, null)))).binaries().getFirst();
        ProjectedBinary lastTwo = binaryRead.project(Set.of(video),
                withLinks("video", Map.of("keyframes", keyframes(null, "DESC", 2, null)))).binaries().getFirst();

        assertThat(offsets(inRange)).containsExactly(12000, 15000);
        assertThat(offsets(lastTwo)).containsExactly(30000, 15000);
    }

    @Test
    void linksAreFollowed_asDeepAsAsked_withTheTargetsPropertiesAsAsked() throws Exception {
        UUID video = root(MP4);
        UUID frame = keyframe(video, 3000);
        UUID thumbnail = binaryWrite.store(new BinaryProvenance.MadeBySystem("imagemagick", null, "thumbnail", Map.of(), frame), content(PNG));
        binaryWrite.writeProperties(thumbnail, Map.of("width", 160, "height", 90), Map.of(), Map.of());
        binaryWrite.link(frame, "imageConversions", thumbnail, Map.of());
        BinaryBinaryLinkProjectionSpec thumbnails = new BinaryBinaryLinkProjectionSpec(null, null, null, null, List.of("width"), null);

        ProjectedBinary projected = binaryRead.project(Set.of(video), withLinks("video", Map.of("keyframes",
                keyframes(null, null, null, Map.of("imageConversions", thumbnails))))).binaries().getFirst();

        ProjectedBinary keyframe = projected.links().get("keyframes").getFirst().binary();
        assertThat(keyframe.binaryId()).isEqualTo(frame);
        assertThat(keyframe.provenance().madeFrom()).isEqualTo(video);
        ProjectedBinary converted = keyframe.links().get("imageConversions").getFirst().binary();
        assertThat(converted.binaryId()).isEqualTo(thumbnail);
        assertThat(converted.properties()).containsOnly(Map.entry("width", 160));
    }

    @Test
    void linksAreFollowedOnlyWhereAskedFor() throws Exception {
        UUID audio = root(MP3);
        UUID transcript = binaryWrite.store(SEEDED, new ByteArrayInputStream(("words " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8)));
        binaryWrite.link(audio, "transcripts", transcript, Map.of("language", "en"));

        assertThat(binaryRead.project(Set.of(audio), BinaryProjectionSpec.ofType("audio")).binaries().getFirst().links()).isEmpty();

        ProjectedBinary projected = binaryRead.project(Set.of(audio),
                withLinks("audio", Map.of("transcripts", BinaryBinaryLinkProjectionSpec.ALL))).binaries().getFirst();
        assertThat(projected.links()).containsOnlyKeys("transcripts");
        ProjectedBinaryBinaryLink link = projected.links().get("transcripts").getFirst();
        assertThat(link.properties()).containsOnly(Map.entry("language", "en"));
        assertThat(link.binary().binaryId()).isEqualTo(transcript);
        assertThat(link.binary().links()).isEmpty();
    }

    @Test
    void allItsProperties_areReturned_declaredBesideTheGroupsExtractionFilled_asTheyWereFound() throws Exception {
        UUID image = image(640);
        binaryWrite.writeProperties(image, Map.of("width", 640),
                Map.of("exif", Map.of("Make", "a camera", "Model", "X-1"), "iptc", Map.of("City", "Lyon")), Map.of("megapixels", 0.3));

        ProjectedBinary projected = binaryRead.project(Set.of(image), BinaryProjectionSpec.ofType("image")).binaries().getFirst();

        assertThat(projected.properties()).isEqualTo(Map.of("width", 640,
                "extracted", Map.of("exif", Map.of("Make", "a camera", "Model", "X-1"), "iptc", Map.of("City", "Lyon")),
                "calculated", Map.of("megapixels", 0.3)));
    }

    @Test
    void namedProperties_areReturnedInTheSameShape_aPathAsFarAsItGoes_aGroupWhole() throws Exception {
        UUID image = image(640);
        binaryWrite.writeProperties(image, Map.of("width", 640),
                Map.of("exif", Map.of("Make", "a camera", "Model", "X-1"), "iptc", Map.of("City", "Lyon")), Map.of("megapixels", 0.3));

        ProjectedBinary projected = binaryRead.project(Set.of(image), new BinaryProjectionSpec("image", null,
                List.of("width", "extracted.exif.Make", "extracted.xmp.Rating", "calculated"), null, null, null, null, null, Map.of()))
                .binaries().getFirst();

        assertThat(projected.properties()).isEqualTo(Map.of("width", 640,
                "extracted", Map.of("exif", Map.of("Make", "a camera")),
                "calculated", Map.of("megapixels", 0.3)));
    }

    @Test
    void whatTheSpecNames_mustExist_withValuesItsPropertiesCanHave() throws Exception {
        Set<UUID> scope = Set.of(image(100));

        assertThatThrownBy(() -> binaryRead.project(scope, BinaryProjectionSpec.ofType("hologram")))
                .hasMessageContaining("No binary type 'hologram'");
        assertThatThrownBy(() -> binaryRead.project(scope, images(new PropertyValuePredicate("durationMs", Operator.EQUALS, "1"), null, null, null)))
                .hasMessageContaining("Binary type 'image' has no property 'durationMs'");
        assertThatThrownBy(() -> binaryRead.project(scope, images(new PropertyValuePredicate("width", Operator.EQUALS, "wide"), null, null, null)))
                .hasMessageContaining("'wide' isn't a value 'width' can have (INTEGER)");
        assertThatThrownBy(() -> binaryRead.project(scope, withLinks("image", Map.of("keyframes", BinaryBinaryLinkProjectionSpec.ALL))))
                .hasMessageContaining("No perspective 'keyframes' here");
        assertThatThrownBy(() -> binaryRead.project(scope,
                new BinaryProjectionSpec("image", null, List.of("nope"), null, null, null, null, null, null)))
                .hasMessageContaining("'nope' is neither a property declared here nor in [extracted, calculated]");
    }
}
