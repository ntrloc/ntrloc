/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.ImplementTraitMutation;
import org.ntrloc.graph.configuration.schema.mutation.RestoreDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.DefinedInView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Item–binary link types in the schema (docs/ntrloc-binary-space-plan.md §5.3): declared on an item type or trait by their
// item end, which accepts a binary type or trait, with properties of their own; inherited as item links are; their names
// a namespace of their own; removed and restored like any schema element.
class BinaryLinkSchemaIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Test
    void aBinaryLink_isDeclaredOnAnItemType_withWhatItAccepts_andItsOwnProperties() {
        String name = uniqueName("Book");
        UUID book = createType(name);

        schemaService.applyMutations(List.of(new CreateBinaryLinkDefinitionMutation(
                perspective(book, "cover", 0, 1, "image"),
                List.of(new CreatePropertyDefinitionMutation("caption", "d", PropertyType.STRING, PropertyCardinality.SINGLE,
                        PropertyUsage.OPTIONAL, false)),
                List.of())));

        AdminBinaryLinkPerspectiveView cover = type(name).binaryLinks().get("cover");
        assertThat(cover.accepts()).isEqualTo("image");
        assertThat(cover.minCardinality()).isZero();
        assertThat(cover.maxCardinality()).isOne();
        assertThat(cover.definedIn()).isNull();
        assertThat(binaryLink(cover.linkId()).properties()).extracting(AdminPropertyDefinitionView::name).containsExactly("caption");
    }

    @Test
    void aTraitsBinaryLinks_andASupertypes_areAnItemTypesToo() {
        String traitName = uniqueName("Recorded");
        schemaService.applyMutations(List.of(new CreateTraitDefinitionMutation(traitName, "d", List.of(), List.of(), null)));
        UUID trait = schemaService.getAdminSchema().traits().stream().filter(t -> t.name().equals(traitName)).findFirst().orElseThrow().id();
        String parentName = uniqueName("Work");
        UUID parent = createType(parentName);
        String childName = uniqueName("Album");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(childName, "d", List.of(), parent, false, null)));
        UUID child = type(childName).id();
        schemaService.applyMutations(List.of(new ImplementTraitMutation(child, trait)));

        schemaService.applyMutations(List.of(
                new CreateBinaryLinkDefinitionMutation(perspective(trait, "recording", 1, 1, "transcribable"), List.of(), List.of()),
                new CreateBinaryLinkDefinitionMutation(perspective(parent, "attachments", 0, null, null), List.of(), List.of())));

        AdminItemDefinitionView album = type(childName);
        assertThat(album.binaryLinks()).containsOnlyKeys("recording", "attachments");
        assertThat(album.binaryLinks().get("recording").definedIn()).isEqualTo(new DefinedInView("trait", traitName));
        assertThat(album.binaryLinks().get("attachments").definedIn()).isEqualTo(new DefinedInView("supertype", parentName));
        assertThat(album.binaryLinks().get("attachments").accepts()).as("any binary").isNull();
    }

    @Test
    void aBinaryLinksName_mayRepeatAPropertysOrAnItemLinks_butNotAnotherBinaryLinks() {
        String name = uniqueName("Book");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(new CreatePropertyDefinitionMutation(
                "title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)), null, false, null)));
        UUID book = type(name).id();
        UUID author = createType(uniqueName("Author"));
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(book, "cover", "d", 0, null),
                new CreatePerspectiveDefinitionMutation(author, "books", "d", 0, null)))));

        schemaService.applyMutations(List.of(
                new CreateBinaryLinkDefinitionMutation(perspective(book, "title", 0, 1, "image"), List.of(), List.of()),
                new CreateBinaryLinkDefinitionMutation(perspective(book, "cover", 0, 1, "image"), List.of(), List.of())));
        assertThat(type(name).binaryLinks()).containsOnlyKeys("title", "cover");

        assertThatThrownBy(() -> schemaService.applyMutations(List.of(
                new CreateBinaryLinkDefinitionMutation(perspective(book, "cover", 0, null, "document"), List.of(), List.of()))))
                .hasMessageContaining("'cover'");
    }

    @Test
    void whatABinaryLinkSays_mustMakeSense() {
        UUID book = createType(uniqueName("Book"));

        assertThatThrownBy(() -> create(perspective(book, "cover", 0, 1, "hologram")))
                .hasMessageContaining("No binary type or trait 'hologram'");
        assertThatThrownBy(() -> create(perspective(book, "cover", 2, 1, "image")))
                .hasMessageContaining("has a maximum (1) below its minimum (2)");
        assertThatThrownBy(() -> create(perspective(UUID.randomUUID(), "cover", 0, 1, "image")))
                .hasMessageContaining("Unknown item or trait");
        assertThatThrownBy(() -> create(new CreateBinaryLinkPerspectiveDefinitionMutation(book, "Ref", "cover", "d", 0, 1, "image")))
                .hasMessageContaining("needs exactly one of itemId and itemRefId");
    }

    @Test
    void aBinaryLinksPerspective_canBeRenamed_reLimited_andAcceptSomethingElse() {
        String name = uniqueName("Book");
        UUID book = createType(name);
        create(perspective(book, "cover", 0, 1, "image"));
        UUID cover = type(name).binaryLinks().get("cover").id();

        schemaService.applyMutations(List.of(new UpdateBinaryLinkPerspectiveDefinitionMutation(cover, "scans", "d", 0, null, "document")));

        AdminBinaryLinkPerspectiveView scans = type(name).binaryLinks().get("scans");
        assertThat(scans.id()).isEqualTo(cover);
        assertThat(scans.accepts()).isEqualTo("document");
        assertThat(scans.maxCardinality()).isNull();
        assertThat(type(name).binaryLinks()).doesNotContainKey("cover");
    }

    @Test
    void aBinaryLinksProperties_areAddedAsAnyLinksAre() {
        String name = uniqueName("Book");
        UUID book = createType(name);
        create(perspective(book, "cover", 0, 1, "image"));
        UUID linkId = type(name).binaryLinks().get("cover").linkId();

        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.BINARY_LINK, linkId, "credit", "d",
                PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)));

        assertThat(binaryLink(linkId).properties()).extracting(AdminPropertyDefinitionView::name).containsExactly("credit");
    }

    @Test
    void aRemovedBinaryLink_leaves_andComesBack() {
        String name = uniqueName("Book");
        UUID book = createType(name);
        create(perspective(book, "cover", 0, 1, "image"));
        UUID linkId = type(name).binaryLinks().get("cover").linkId();

        schemaService.applyMutations(List.of(new DeleteBinaryLinkDefinitionMutation(linkId)));
        assertThat(type(name).binaryLinks()).isEmpty();
        assertThat(schemaService.getAdminSchema().binaryLinks()).extracting(AdminBinaryLinkView::id).doesNotContain(linkId);

        schemaService.applyMutations(List.of(new RestoreDefinitionMutation(linkId, null)));
        assertThat(type(name).binaryLinks().get("cover").linkId()).isEqualTo(linkId);
    }

    @Test
    void removingAnItemType_takesItsBinaryLinksAlong_andRestoringItBringsThemBack() {
        String name = uniqueName("Book");
        UUID book = createType(name);
        create(perspective(book, "cover", 0, 1, "image"));
        UUID linkId = type(name).binaryLinks().get("cover").linkId();

        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(book)));
        assertThat(schemaService.getAdminSchema().binaryLinks()).extracting(AdminBinaryLinkView::id).doesNotContain(linkId);

        schemaService.applyMutations(List.of(new RestoreDefinitionMutation(book, null)));
        assertThat(type(name).binaryLinks().get("cover").linkId()).isEqualTo(linkId);
    }

    private void create(CreateBinaryLinkPerspectiveDefinitionMutation perspective) {
        schemaService.applyMutations(List.of(new CreateBinaryLinkDefinitionMutation(perspective, List.of(), List.of())));
    }

    private static CreateBinaryLinkPerspectiveDefinitionMutation perspective(UUID on, String name, int min, Integer max, String accepts) {
        return new CreateBinaryLinkPerspectiveDefinitionMutation(on, null, name, "d", min, max, accepts);
    }

    private UUID createType(String name) {
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(), null, false, null)));
        return type(name).id();
    }

    private AdminItemDefinitionView type(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    private AdminBinaryLinkView binaryLink(UUID id) {
        return schemaService.getAdminSchema().binaryLinks().stream().filter(l -> l.id().equals(id)).findFirst().orElseThrow();
    }

    private static String uniqueName(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "");
    }
}
