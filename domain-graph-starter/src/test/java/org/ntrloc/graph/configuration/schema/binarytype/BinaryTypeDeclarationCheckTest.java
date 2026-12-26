/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTypeDeclarations.Link;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTypeDeclarations.Perspective;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTypeDeclarations.Property;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTypeDeclarations.Trait;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTypeDeclarations.Type;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The registrar checks declarations before writing any of them: a mistake stops startup, naming what's wrong. */
class BinaryTypeDeclarationCheckTest {

    private static final Type UNKNOWN = type(BinarySchema.UNKNOWN, null, List.of());

    private static Type type(String name, String supertype, List<String> mimeTypes) {
        return new Type(name, name, supertype, false, mimeTypes, List.of(), List.of());
    }

    private static void check(List<Type> types, List<Trait> traits) {
        List<Type> withFallback = new ArrayList<>(types);
        withFallback.add(UNKNOWN);
        BinaryTypeRegistrar.check(withFallback, traits, List.of());
    }

    private static void checkLinks(List<Type> types, List<Trait> traits, List<Link> links) {
        List<Type> withFallback = new ArrayList<>(types);
        withFallback.add(UNKNOWN);
        BinaryTypeRegistrar.check(withFallback, traits, links);
    }

    private static Perspective perspective(String on, String name) {
        return new Perspective(on, name, name, 0, null);
    }

    private static Property property(String name) {
        return new Property(name, name, PropertyType.STRING);
    }

    @Test
    void theCoreDeclarations_pass() {
        CoreBinaryTypes core = new CoreBinaryTypes();
        assertThatCode(() -> BinaryTypeRegistrar.check(core.types(), core.traits(), core.links())).doesNotThrowAnyException();
    }

    @Test
    void theFallbackType_mustBeDeclared() {
        assertThatThrownBy(() -> BinaryTypeRegistrar.check(List.of(type("image", null, List.of())), List.of(), List.of()))
                .hasMessageContaining("fallback binary type 'unknown' isn't declared");
    }

    @Test
    void aTypeName_canBeDeclaredOnlyOnce() {
        assertThatThrownBy(() -> check(List.of(type("image", null, List.of()), type("image", null, List.of())), List.of()))
                .hasMessageContaining("binary type 'image' is declared twice");
    }

    @Test
    void supertypesAndTraits_mustBeDeclared() {
        Type raster = new Type("raster", "", "image", false, List.of(), List.of("dimensions"), List.of());

        assertThatThrownBy(() -> check(List.of(raster), List.of()))
                .hasMessageContaining("undeclared supertype 'image'")
                .hasMessageContaining("undeclared trait 'dimensions'");
    }

    @Test
    void aMimeType_belongsToOneTypeOnly() {
        assertThatThrownBy(() -> check(List.of(type("raster", null, List.of("image/png")), type("photo", null, List.of("image/png"))), List.of()))
                .hasMessageContaining("'image/png' is claimed by both 'raster' and 'photo'");
    }

    @Test
    void mimeTypes_areLowerCase_withAtMostAWildcardSubtype() {
        assertThatThrownBy(() -> check(List.of(type("image", null, List.of("Image/PNG", "*/*"))), List.of()))
                .hasMessageContaining("'Image/PNG', which isn't")
                .hasMessageContaining("'*/*', which isn't");
    }

    @Test
    void anAbstractType_isNeverRecognized_soClaimsNoMimeTypes() {
        Type image = new Type("image", "", null, true, List.of("image/*"), List.of(), List.of());

        assertThatThrownBy(() -> check(List.of(image), List.of()))
                .hasMessageContaining("'image' is abstract, so it can't be recognized by mime types");
    }

    @Test
    void aType_cantBeItsOwnSupertype() {
        assertThatThrownBy(() -> check(List.of(type("a", "b", List.of()), type("b", "a", List.of())), List.of()))
                .hasMessageContaining("binary type 'a' is its own supertype");
    }

    @Test
    void aType_cantGetTheSamePropertyNameTwice_fromItsSupertypesOrTraits() {
        Trait dimensions = new Trait("dimensions", "", List.of(property("width")));
        Type image = new Type("image", "", null, false, List.of(), List.of("dimensions"), List.of());
        Type raster = new Type("raster", "", "image", false, List.of(), List.of(), List.of(property("width")));

        assertThatThrownBy(() -> check(List.of(image, raster), List.of(dimensions)))
                .hasMessageContaining("binary type 'raster' gets property 'width' from both binary type 'raster' and trait 'dimensions'");
    }

    @Test
    void aType_cantDeclareAPropertyNamedForTheGroupsExtractionFills() {
        Type image = new Type("image", "", null, false, List.of(), List.of(), List.of(property("extracted")));

        assertThatThrownBy(() -> check(List.of(image), List.of()))
                .hasMessageContaining("binary type 'image' declares property 'extracted', the name of a group every binary has");
    }

    @Test
    void aLinksPerspectives_areOnDeclaredTypesOrTraits() {
        Link keyframe = new Link(List.of(perspective("video", "keyframes"), perspective("raster", "keyframeOf")), List.of());

        assertThatThrownBy(() -> checkLinks(List.of(type("video", null, List.of())), List.of(), List.of(keyframe)))
                .hasMessageContaining("perspective 'keyframeOf' is on 'raster', which isn't a declared binary type or trait");
    }

    @Test
    void aLink_hasOnePerspectiveOrTwo() {
        Type image = type("image", null, List.of());
        Link three = new Link(List.of(perspective("image", "a"), perspective("image", "b"), perspective("image", "c")), List.of());

        assertThatThrownBy(() -> checkLinks(List.of(image), List.of(), List.of(three)))
                .hasMessageContaining("must have one perspective (symmetric) or two");
    }

    @Test
    void aType_cantSeeTwoPerspectivesOfTheSameName_orOneNamedLikeAProperty() {
        Trait dimensions = new Trait("dimensions", "", List.of(property("width")));
        Type image = new Type("image", "", null, false, List.of(), List.of("dimensions"), List.of());
        Type raster = new Type("raster", "", "image", false, List.of(), List.of(), List.of());
        Link crop = new Link(List.of(perspective("image", "crops"), perspective("raster", "width")), List.of());
        Link other = new Link(List.of(perspective("raster", "crops"), perspective("image", "otherOf")), List.of());

        assertThatThrownBy(() -> checkLinks(List.of(image, raster), List.of(dimensions), List.of(crop, other)))
                .hasMessageContaining("binary type 'raster' gets perspective 'crops' from both 'image' and 'raster'")
                .hasMessageContaining("binary type 'raster' has both a property and a perspective named 'width'");
    }

    @Test
    void onlyALinksProperties_canBeRequired() {
        Property required = new Property("width", "", PropertyType.INTEGER, PropertyUsage.REQUIRED);
        Type image = new Type("image", "", null, false, List.of(), List.of(), List.of(required));

        assertThatThrownBy(() -> check(List.of(image), List.of()))
                .hasMessageContaining("binary type 'image''s property 'width' can only be optional");
    }

    @Test
    void aPerspectivesCardinality_mustBePossible() {
        Type image = type("image", null, List.of());
        Link link = new Link(List.of(new Perspective("image", "a", "", 2, 1), perspective("image", "b")), List.of());

        assertThatThrownBy(() -> checkLinks(List.of(image), List.of(), List.of(link)))
                .hasMessageContaining("perspective 'a' on 'image' has an impossible cardinality");
    }
}
