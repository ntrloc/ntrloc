/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A small registry: image (dimensions; colorSpace) -> raster, vector; text; unknown; and a crop link, image to raster.
 */
class BinarySchemaTest {

    private final BinaryTrait dimensions = new BinaryTrait(UUID.randomUUID(), "dimensions", null);
    private final BinaryType image = new BinaryType(UUID.randomUUID(), "image", null, null, false, List.of(dimensions.id()), List.of("image/*"));
    private final BinaryType raster = new BinaryType(UUID.randomUUID(), "raster", null, image.id(), false, List.of(), List.of("image/png"));
    private final BinaryType vector = new BinaryType(UUID.randomUUID(), "vector", null, image.id(), false, List.of(), List.of("application/postscript"));
    private final BinaryType text = new BinaryType(UUID.randomUUID(), "text", null, null, false, List.of(), List.of("text/*"));
    private final BinaryType unknown = new BinaryType(UUID.randomUUID(), BinarySchema.UNKNOWN, null, null, false, List.of(), List.of());

    private final UUID cropId = UUID.randomUUID();
    private final BinaryLinkPerspective crops = new BinaryLinkPerspective(UUID.randomUUID(), cropId, image.id(), "crops", null, 0, null);
    private final BinaryLinkPerspective cropOf = new BinaryLinkPerspective(UUID.randomUUID(), cropId, raster.id(), "cropOf", null, 0, 1);
    private final BinaryLinkType crop = new BinaryLinkType(cropId, List.of(crops, cropOf));

    private final BinaryPropertyDefinition width = property("width", PropertyType.INTEGER, null, dimensions.id(), null);
    private final BinaryPropertyDefinition colorSpace = property("colorSpace", PropertyType.STRING, image.id(), null, null);
    private final BinaryPropertyDefinition encoding = property("encoding", PropertyType.STRING, text.id(), null, null);
    private final BinaryPropertyDefinition region = property("x", PropertyType.DECIMAL, null, null, cropId);

    private final BinarySchema schema = new BinarySchema(List.of(image, raster, vector, text, unknown), List.of(dimensions),
            List.of(crop), List.of(width, colorSpace, encoding, region));

    private static BinaryPropertyDefinition property(String name, PropertyType type, UUID parentType, UUID parentTrait, UUID parentLink) {
        return new BinaryPropertyDefinition(UUID.randomUUID(), name, null, type, PropertyUsage.OPTIONAL, parentType, parentTrait, parentLink);
    }

    @Test
    void anExactMimeType_beatsAWildcard() {
        assertThat(schema.recognize("image/png")).isEqualTo(raster);
        assertThat(schema.recognize("image/jpeg")).isEqualTo(image);
    }

    @Test
    void aMimeType_isRecognizedWhateverItsCaseOrParameters() {
        assertThat(schema.recognize("Text/Plain; charset=UTF-8")).isEqualTo(text);
    }

    @Test
    void recognitionGoesByMimeType_notByItsFamilyName() {
        assertThat(schema.recognize("application/postscript")).isEqualTo(vector);
    }

    @Test
    void anythingNotRecognized_isUnknown() {
        assertThat(schema.recognize("application/octet-stream")).isEqualTo(unknown);
        assertThat(schema.recognize(null)).isEqualTo(unknown);
        assertThat(schema.recognize("nonsense")).isEqualTo(unknown);
    }

    @Test
    void aSubtype_isAlsoItsSupertype() {
        assertThat(schema.lineage(raster)).containsExactly(raster, image);
        assertThat(schema.isA(raster, image)).isTrue();
        assertThat(schema.isA(image, raster)).isFalse();
    }

    @Test
    void aSubtype_hasItsSupertypesTraits_andTheirProperties() {
        assertThat(schema.traitsOf(raster)).containsExactly(dimensions);
        assertThat(schema.propertiesOf(raster)).containsExactlyInAnyOrder(width, colorSpace);
        assertThat(schema.propertiesOf(text)).containsExactly(encoding);
    }

    @Test
    void aType_seesLinksThroughItsOwnAndItsSupertypesPerspectives() {
        assertThat(schema.perspectivesOf(raster)).containsExactlyInAnyOrder(crops, cropOf);
        assertThat(schema.perspectivesOf(vector)).containsExactly(crops);
        assertThat(schema.perspectivesOf(text)).isEmpty();
        assertThat(crop.other(crops)).isEqualTo(cropOf);
    }

    @Test
    void aLinksProperties_areTheLinks_notTheTypes() {
        assertThat(schema.propertiesOf(crop)).containsExactly(region);
        assertThat(schema.propertiesOf(raster)).doesNotContain(region);
    }
}
