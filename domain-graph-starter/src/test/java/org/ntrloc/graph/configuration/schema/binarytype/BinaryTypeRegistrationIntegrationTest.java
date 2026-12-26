/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.binary.BinaryReadService;
import org.ntrloc.graph.inventory.binary.BinaryWriteService;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.graph.inventory.binary.TestBinaries.SEEDED;

/** The core binary types as registered at startup, and the type content gets when it's stored. */
class BinaryTypeRegistrationIntegrationTest extends AbstractIntegrationTest {

    /** A PNG's signature and header chunk: enough for content detection to say image/png. */
    private static final byte[] PNG_HEADER = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n',
            0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0};

    @Autowired private BinarySchemaService schemaService;
    @Autowired private BinaryTypeRegistrar registrar;
    @Autowired private BinaryWriteService binaryWrite;
    @Autowired private BinaryReadService binaryRead;

    private BinaryType typeOf(UUID binaryId) {
        UUID typeId = binaryRead.binary(binaryId).orElseThrow().binaryTypeId();
        return schemaService.schema().type(typeId).orElseThrow();
    }

    private BinaryType type(String name) {
        return schemaService.schema().type(name).orElseThrow();
    }

    @Test
    void theCoreTypes_areRegistered_withTheirSupertypesTraitsAndProperties() {
        BinarySchema schema = schemaService.schema();

        assertThat(schema.lineage(type("raster"))).extracting(BinaryType::name).containsExactly("raster", "image");
        assertThat(schema.traitsOf(type("raster"))).extracting(BinaryTrait::name).containsExactlyInAnyOrder("dimensions", "convertibleToImage");
        assertThat(schema.propertiesOf(type("raster"))).extracting(BinaryPropertyDefinition::name)
                .containsExactlyInAnyOrder("width", "height", "colorSpace", "bitDepth");
        assertThat(schema.recognize("application/postscript").name()).isEqualTo("vector");
    }

    @Test
    void theCoreLinks_areRegistered_withAPerspectiveOnEachSide() {
        BinarySchema schema = schemaService.schema();
        BinaryLinkPerspective keyframes = schema.perspective(type("video"), "keyframes").orElseThrow();

        BinaryLinkPerspective keyframeOf = schema.linkTypeOf(keyframes).other(keyframes);

        assertThat(keyframeOf.name()).isEqualTo("keyframeOf");
        assertThat(schema.entityName(keyframeOf.entityId())).contains("raster");
        assertThat(keyframeOf.maxCardinality()).isEqualTo(1);
        assertThat(schema.propertiesOf(schema.linkTypeOf(keyframes))).extracting(BinaryPropertyDefinition::name)
                .containsExactlyInAnyOrder("offsetMs", "sceneScore");
        assertThat(schema.perspectivesOf(type("audio"))).extracting(BinaryLinkPerspective::name)
                .contains("transcripts", "audioConversions", "convertedFrom", "audioTrackOf");
    }

    @Test
    void registeringAgain_keepsEveryId() {
        BinarySchema before = schemaService.schema();

        registrar.afterSingletonsInstantiated();

        BinarySchema after = schemaService.schema();
        assertThat(after).isNotSameAs(before);
        assertThat(after.types()).containsExactlyInAnyOrderElementsOf(before.types());
        assertThat(after.propertiesOf(type("video"))).containsExactlyInAnyOrderElementsOf(before.propertiesOf(before.type("video").orElseThrow()));
        assertThat(after.linkTypes()).containsExactlyInAnyOrderElementsOf(before.linkTypes());
    }

    @Test
    void storedContent_getsTheTypeItsContentIsRecognizedAs() throws Exception {
        UUID png = binaryWrite.store(SEEDED, new ByteArrayInputStream(PNG_HEADER));
        UUID text = binaryWrite.store(SEEDED, new ByteArrayInputStream(("plain text " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8)));
        UUID opaque = binaryWrite.store(SEEDED, new ByteArrayInputStream(new byte[] {0, 1, 2, 3, 0, (byte) 0xff, 0, 7}));

        assertThat(typeOf(png).name()).isEqualTo("raster");
        assertThat(typeOf(text).name()).isEqualTo("text");
        assertThat(typeOf(opaque).name()).isEqualTo(BinarySchema.UNKNOWN);
    }
}
