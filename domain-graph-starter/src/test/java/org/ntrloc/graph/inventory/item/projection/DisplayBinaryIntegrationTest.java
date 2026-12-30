/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.DisplayBinary;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.role.Role.RoleBinaryLink;
import org.ntrloc.graph.inventory.binary.BinaryWriteService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.SetDisplayBinaryMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.IdBinaryReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;
import static org.ntrloc.graph.inventory.binary.TestBinaries.SEEDED;

/**
 * An item type's display binary: one of its binary links, holding at most one binary, whose binary represents its items
 * visually, returned on every projected item as displayBinary (id, mime type, url) -- at the top or through links,
 * inherited by subtypes, as far as the caller may read that binary link -- and guarded like a display label's
 * properties.
 */
class DisplayBinaryIntegrationTest extends AbstractIntegrationTest {

    /** The smallest valid PNG: 1x1. */
    private static final byte[] PNG = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");

    @Autowired private SchemaService schemaService;
    @Autowired private MutationRequestProcessor processor;
    @Autowired private ItemReadService reads;
    @Autowired private BinaryWriteService binaryWrite;
    @Autowired private UserStore userStore;
    @Autowired private TestRoles roles;
    @Autowired private ManualCategoryAssignmentService categoryAssignment;

    private NtrlocPrincipal admin;
    private String cover, special, product;
    private AdminItemDefinitionView coverType;

    @BeforeEach
    void setUp() {
        var user = userStore.createUser("Display Admin", "display-binary-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        cover = "Cover-" + suffix;
        special = "SpecialCover-" + suffix;
        product = "Product-" + suffix;
        schemaService.applyMutations(List.of(
                new CreateItemDefinitionMutation(cover, "d", List.of(
                        new CreatePropertyDefinitionMutation("title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                        null, false, "title"),
                new CreateItemDefinitionMutation(product, "d", List.of(), null, false, null)));
        coverType = type(cover);
        schemaService.applyMutations(List.of(
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(coverType.id(), null, "image", "d", 0, 1, null),
                        List.of(), List.of()),
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(coverType.id(), null, "proofs", "d", 0, null, null),
                        List.of(), List.of()),
                new CreateItemDefinitionMutation(special, "d", List.of(), coverType.id(), false, null),
                new CreateLinkDefinitionMutation(List.of(), List.of(
                        new CreatePerspectiveDefinitionMutation(type(product).id(), "cover", "d", 0, null),
                        new CreatePerspectiveDefinitionMutation(coverType.id(), "coverOf", "d", 0, null)))));
        coverType = type(cover);
        schemaService.applyMutations(List.of(new SetDisplayBinaryMutation(coverType.id(), binaryLink("image").id())));
    }

    @Test
    void anItemReturnsItsDisplayBinary_idMimeTypeAndUrl_whateverPropertiesAreAsked() {
        UUID image = store();
        UUID item = create(cover, "Widget cover");
        UUID link = attach(item, "image", image);
        var expected = new DisplayBinary(image.toString(), "image/png", "http://binary/api/items/" + item + "/binary-links/" + link + "/content");

        ProjectedItem one = reads.project(shown(cover, item, null, List.of("title")), "http://binary", admin).orElseThrow();
        ProjectedItem listed = reads.project(shown(cover, List.of("title")), "http://binary", admin).items().getFirst();

        assertThat(one.displayBinary()).isEqualTo(expected);
        assertThat(listed.displayBinary()).isEqualTo(expected);
        assertThat(type(cover).displayBinaryPerspectiveId()).isEqualTo(binaryLink("image").id());
    }

    @Test
    void itemsReachedThroughLinks_andOfSubtypes_haveTheirsToo() {
        UUID image = store();
        UUID specialCover = create(special, "Special");
        attach(specialCover, "image", image);
        UUID p = create(product, null);
        processor.process(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(new ExistingItemReference(p), "cover",
                new ExistingItemReference(specialCover), Map.of()))), admin);

        ProjectedItem projected = reads.project(shown(product, p, Map.of("cover", new LinkProjectionSpec(null)), null),
                "http://binary", admin).orElseThrow();

        assertThat(projected.displayBinary()).isNull();
        assertThat(projected.links().get("cover").getFirst().item().displayBinary().id()).isEqualTo(image.toString());
    }

    @Test
    void noDisplayBinary_withoutABinary_orWhenCleared() {
        UUID bare = create(cover, "Bare");
        assertThat(reads.project(shown(cover, bare, null, null), "http://binary", admin).orElseThrow().displayBinary()).isNull();

        attach(create(cover, "Imaged"), "image", store());
        schemaService.applyMutations(List.of(new SetDisplayBinaryMutation(coverType.id(), null)));

        assertThat(reads.project(shown(cover, null), "http://binary", admin).items()).allSatisfy(i -> assertThat(i.displayBinary()).isNull());
    }

    @Test
    void aProjectionThatDoesntAskForIt_getsNone() {
        UUID item = create(cover, "Unasked");
        attach(item, "image", store());
        UUID p = create(product, null);
        processor.process(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(new ExistingItemReference(p), "cover",
                new ExistingItemReference(item), Map.of()))), admin);

        assertThat(reads.project(new ItemProjectionSpec(cover, item), "http://binary", admin).orElseThrow().displayBinary()).isNull();
        assertThat(reads.project(new ItemProjectionSpec(product, p, Map.of("cover", new LinkProjectionSpec(null))), "http://binary", admin)
                .orElseThrow().links().get("cover").getFirst().item().displayBinary()).isNull();
        assertThat(reads.project(new CollectionProjectionSpec(cover, null, null, null, null, null, null, null, null, null, null), "http://binary", admin)
                .items()).allSatisfy(i -> assertThat(i.displayBinary()).isNull());
    }

    @Test
    void aViewer_seesTheDisplayBinary_onlyWhereTheirRoleReadsItsBinaryLink() {
        UUID item = create(cover, "Guarded");
        attach(item, "image", store());
        UUID category = roles.category(coverType.id());
        categoryAssignment.addItemCategory(item, category, admin, "test");
        NtrlocPrincipal plain = user();
        NtrlocPrincipal seeing = user();
        roles.viewer(coverType.id()).categories(category).grantToUser(plain.id());
        roles.viewer(coverType.id()).categories(category).binaryLink(RoleBinaryLink.of(binaryLink("image").id(), List.of()))
                .grantToUser(seeing.id());

        assertThat(reads.project(shown(cover, item, null, null), "http://binary", plain).orElseThrow().displayBinary()).isNull();
        assertThat(reads.project(shown(cover, item, null, null), "http://binary", seeing).orElseThrow().displayBinary()).isNotNull();
    }

    @Test
    void onlyABinaryLinkOfTheType_holdingAtMostOne_canBeTheDisplayBinary() {
        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new SetDisplayBinaryMutation(coverType.id(), binaryLink("proofs").id()))))
                .hasMessageContaining("A display binary link holds at most one binary: " + cover + "'s 'proofs'");
        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new SetDisplayBinaryMutation(type(product).id(), binaryLink("image").id()))))
                .hasMessageContaining("must be one of the item type's own (or inherited) binary links: " + product);
        AdminBinaryLinkPerspectiveView image = binaryLink("image");
        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new UpdateBinaryLinkPerspectiveDefinitionMutation(image.id(), "image",
                image.description(), 0, 2, null))))
                .hasMessageContaining("A display binary link holds at most one binary");
    }

    @Test
    void theDisplayBinaryLinkCantBeRemoved_whileItIsOne_butAnotherCan() {
        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new DeleteBinaryLinkDefinitionMutation(binaryLink("image").linkId()))))
                .hasMessageContaining("Display binaries still use what this change removes; change them first: " + cover + "'s is 'image'");

        schemaService.applyMutations(List.of(new DeleteBinaryLinkDefinitionMutation(binaryLink("proofs").linkId())));
        assertThat(type(cover).binaryLinks()).containsOnlyKeys("image");
    }

    /** Projections asking for display binaries (ProjectionSpec.includeDisplayBinary). */
    private static ItemProjectionSpec shown(String typeName, UUID id, Map<String, LinkProjectionSpec> links, List<String> properties) {
        return new ItemProjectionSpec(typeName, id, links, properties, null, null, true);
    }

    private static CollectionProjectionSpec shown(String typeName, List<String> properties) {
        return new CollectionProjectionSpec(typeName, null, null, null, null, null, null, null, null, null, null, properties, null, null, null, true);
    }

    private UUID create(String typeName, String title) {
        Map<String, Object> properties = title == null ? Map.of() : Map.of("title", title);
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, properties)), List.of()), admin)
                .items().getFirst().itemId();
    }

    private UUID attach(UUID item, String binaryLink, UUID binary) {
        return processor.process(new MutationRequest(List.of(), List.of(),
                List.of(new BinaryLinkCreateMutation(new ExistingItemReference(item), binaryLink, new IdBinaryReference(binary), Map.of())), null), admin).binaryLinks().getFirst().linkId();
    }

    private UUID store() {
        byte[] tail = UUID.randomUUID().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] bytes = java.util.Arrays.copyOf(PNG, PNG.length + tail.length);
        System.arraycopy(tail, 0, bytes, PNG.length, tail.length);
        try {
            return binaryWrite.store(SEEDED, new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private NtrlocPrincipal user() {
        var user = userStore.createUser("Viewer", "display-viewer-" + UUID.randomUUID() + "@example.com", false);
        return TestPrincipals.of(user.id(), "Viewer", user.email(), Set.of(), false);
    }

    private AdminItemDefinitionView type(String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
    }

    private AdminBinaryLinkPerspectiveView binaryLink(String name) {
        return type(cover).binaryLinks().get(name);
    }
}
