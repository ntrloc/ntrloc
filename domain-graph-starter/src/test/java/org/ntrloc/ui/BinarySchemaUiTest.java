/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The Schema screen's Binary Types and Binary Traits sections: the binary schema declared in code, read the way item
 * types and traits are -- own and inherited properties, each inherited one saying where it comes from, and binary links
 * drawn as item links are, with their properties. Read only, so the core binary types are all there is to see.
 */
class BinarySchemaUiTest extends AbstractUiIntegrationTest {

    private SchemaPage schema;

    @BeforeEach
    void openSchema() {
        openAdminUiAs(admin(), "/schema");
        schema = SchemaPage.of(driver);
    }

    @Test
    void aBinaryType_showsItsOwnAndInheritedPropertiesAndLinks_asAnItemTypeDoes() {
        schema.openSection("Binary Types");
        assertThat(schema.contentText()).isEqualTo("Select a binary type.");
        assertThat(schema.traitNames()).contains("image", "raster", "video");

        schema.selectTrait("raster");

        assertThat(schema.itemTypeOverview())
                .containsEntry("Binary type name", "raster")
                .containsEntry("Abstract type", "No")
                .containsEntry("Parent type", "image")
                .containsEntry("Subtypes", "None");
        assertThat(schema.itemTypeOverview().get("MIME types")).contains("image/png", "image/jpeg");
        assertThat(schema.propertyRows()).contains(
                List.of("bitDepth (supertype)", "Bits per channel", "Integer (optional)"),
                List.of("width (trait)", "Width", "Integer (optional)"));
        assertThat(schema.linkDiagrams()).contains(List.of("keyframeOf (0-1)", "keyframes (0-any)", "video (binary)"));
        assertThat(schema.linkSource("convertedFrom")).isEqualTo("(supertype)");

        schema.expandLink("keyframeOf");
        assertThat(SchemaPage.propertyRows(schema.linkCard("keyframeOf"))).contains(
                List.of("offsetMs", "Where in the video, in milliseconds", "Integer (required)"),
                List.of("sceneScore", "How much the scene changed here", "Decimal (optional)"));
    }

    @Test
    void whereSomethingInheritedComesFrom_opensThere() {
        schema.openSection("Binary Types").selectTrait("raster");

        schema.followLinkSource("convertedFrom", "image");
        assertThat(schema.itemTypeOverview().get("Subtypes")).contains("raster");

        schema.followOverviewLink("raster").followTraitLink("dimensions");
        assertThat(schema.selectedListEntry()).isEqualTo("dimensions");
    }

    @Test
    void aBinaryTrait_showsItsLinks_andTheBinaryTypesBuiltOnIt() {
        schema.openSection("Binary Traits");
        assertThat(schema.contentText()).isEqualTo("Select a binary trait.");

        schema.selectTrait("convertibleToImage");

        assertThat(schema.itemTypeOverview()).containsEntry("Binary trait name", "convertibleToImage");
        assertThat(schema.traitImplementers()).containsExactly("image");
        assertThat(schema.cardText("Properties")).isEqualTo("No properties yet.");
        assertThat(schema.linkDiagrams()).contains(List.of("imageConversions (0-any)", "convertedFrom (0-1)", "image (binary)"));

        schema.followOverviewLink("image");
        assertThat(schema.itemTypeOverview().get("Traits")).contains("convertibleToImage");
        schema.followOverviewLink("convertibleToImage");
        assertThat(schema.selectedListEntry()).isEqualTo("convertibleToImage");
    }
}
