/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.AttachableBinariesSpec;
import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemBinaryLinkProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemEdit;
import org.ntrloc.graph.inventory.item.projection.lang.GroupedBinaryLinkCountSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkedItemsResult;
import org.ntrloc.graph.inventory.item.projection.lang.LinkedItemsSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItemBinaryLink;
import org.ntrloc.graph.inventory.item.projection.lang.UserInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.role.Role.RoleBinaryLink;
import org.ntrloc.graph.inventory.binary.projection.BinaryBinaryLinkProjectionSpec;
import org.ntrloc.graph.inventory.binary.BinaryProvenance;
import org.ntrloc.graph.inventory.binary.projection.ProjectedBinary;
import org.ntrloc.graph.inventory.binary.BinaryWriteService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.IdBinaryReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.configuration.access.role.Role.RoleProperty;
import org.ntrloc.graph.inventory.lang.Operator;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.ntrloc.graph.inventory.lang.Predicate;
import org.ntrloc.graph.inventory.lang.PropertyExistencePredicate;
import org.ntrloc.graph.inventory.lang.NotPredicate;
import org.ntrloc.graph.inventory.lang.OrPredicate;
import org.ntrloc.graph.inventory.lang.AndPredicate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Item projections cross into binary space through binary links: every binary link one hop unless named, each level
 * with its own controls, binary-binary links only where asked for, all as far as the caller may read them; and from a
 * binary, the items holding it (linkedItems).
 */
class ItemBinariesProjectionIntegrationTest extends AbstractIntegrationTest {

    private static final String BASE_URL = "http://binaries.test";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n',
            0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0};

    @Autowired private SchemaService schemaService;
    @Autowired private MutationRequestProcessor processor;
    @Autowired private ItemReadService entityRead;
    @Autowired private BinaryWriteService binaryWrite;
    @Autowired private UserStore userStore;
    @Autowired private TestRoles roles;
    @Autowired private ManualCategoryAssignmentService categoryAssignment;

    private String bookName;
    private NtrlocPrincipal admin;

    @BeforeEach
    void booksWithCoversAndScans() {
        bookName = "Book" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(bookName, "d", List.of(property("title", PropertyType.STRING)),
                null, false, null)));
        UUID bookId = book().id();
        schemaService.applyMutations(List.of(
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(bookId, null, "cover", "d", 0, 1, "image"),
                        List.of(property("caption", PropertyType.STRING)), List.of()),
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(bookId, null, "scans", "d", 0, null, null),
                        List.of(property("page", PropertyType.INTEGER)), List.of())));
        var adminUser = userStore.createUser("Admin", "ibp-admin-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(adminUser.id(), "Admin", adminUser.email(), Set.of(), true);
    }

    @Test
    void withNoBinariesNamed_everyBinaryLinkIsFollowedOneHop_andTheBinarysOwnLinksAreNot() throws Exception {
        UUID book = createBook();
        UUID image = upload();
        processor.process(new MutationRequest(List.of(), List.of(), List.of(new BinaryLinkCreateMutation(new ExistingItemReference(book), "cover",
                new IdBinaryReference(image), Map.of("caption", "First edition"))), null), admin);
        UUID thumbnail = binaryWrite.store(new BinaryProvenance.MadeBySystem("test tool", null, null, Map.of(), image), content());
        binaryWrite.link(image, "imageConversions", thumbnail, Map.of());

        ProjectedItem projected = entityRead.project(new ItemProjectionSpec(bookName, book), BASE_URL, admin).orElseThrow();

        assertThat(projected.binaries()).containsOnlyKeys("cover", "scans");
        assertThat(projected.binaries().get("scans")).isEmpty();
        ProjectedItemBinaryLink cover = projected.binaries().get("cover").getFirst();
        assertThat(cover.link().properties()).containsOnly(Map.entry("caption", "First edition"));
        assertThat(cover.binary().binaryId()).isEqualTo(image);
        assertThat(cover.binary().binaryType()).isEqualTo("raster");
        assertThat(cover.binary().url()).isEqualTo(BASE_URL + "/api/items/" + book + "/binary-links/" + cover.link().linkId() + "/content");
        assertThat(cover.binary().links()).isEmpty();
        assertThat(cover.binary().provenance().uploadedBy()).isEqualTo(new UserInfo(admin.email()));
    }

    @Test
    void aNamedBinaryLink_hasItsOwnFilterSortAndLimit_andFollowsTheBinaryLinksItNames() throws Exception {
        UUID book = createBook();
        UUID first = upload();
        UUID second = upload();
        UUID third = upload();
        attach(book, "scans", first, Map.of("page", 1));
        attach(book, "scans", second, Map.of("page", 2));
        attach(book, "scans", third, Map.of("page", 3));
        UUID thumbnail = binaryWrite.store(new BinaryProvenance.MadeBySystem("test tool", null, null, Map.of(), second), content());
        binaryWrite.link(second, "imageConversions", thumbnail, Map.of());

        ItemBinaryLinkProjectionSpec latestOfTheFirstTwo = new ItemBinaryLinkProjectionSpec(
                new PropertyValuePredicate("page", Operator.LESS_THAN_OR_EQUAL, "2"), "page", "DESC", 1, null,
                Map.of("imageConversions", BinaryBinaryLinkProjectionSpec.ALL));
        ProjectedItem projected = entityRead.project(new ItemProjectionSpec(bookName, book, null, null, null, null, null,
                Map.of("scans", latestOfTheFirstTwo)), BASE_URL, admin).orElseThrow();

        assertThat(projected.binaries()).containsOnlyKeys("scans");
        ProjectedItemBinaryLink scan = projected.binaries().get("scans").getFirst();
        assertThat(projected.binaries().get("scans")).hasSize(1);
        assertThat(scan.binary().binaryId()).isEqualTo(second);
        assertThat(scan.binary().links().get("imageConversions")).extracting(link -> link.binary().binaryId()).containsExactly(thumbnail);
    }

    @Test
    void aPageOfItems_eachHasItsOwnBinaries() throws Exception {
        UUID dune = createBook();
        UUID emma = createBook();
        UUID duneCover = upload();
        UUID emmaCover = upload();
        attach(dune, "cover", duneCover, Map.of());
        attach(emma, "cover", emmaCover, Map.of());

        List<ProjectedItem> items = entityRead.project(new CollectionProjectionSpec(bookName, null, null, null), BASE_URL, admin).items();

        assertThat(items).extracting(i -> i.binaries().get("cover").getFirst().binary().binaryId())
                .containsExactlyInAnyOrderElementsOf(List.of(duneCover, emmaCover));
        assertThat(items.stream().filter(i -> i.itemId().equals(dune)).findFirst().orElseThrow()
                .binaries().get("cover").getFirst().binary().binaryId()).isEqualTo(duneCover);
    }

    @Test
    void aViewer_seesTheBinaryLinksItsRoleReads_withTheLinkPropertiesItLists() throws Exception {
        UUID book = createBook();
        attach(book, "cover", upload(), Map.of("caption", "First edition"));
        attach(book, "scans", upload(), Map.of("page", 1));
        UUID category = roles.category(book().id());
        categoryAssignment.addItemCategory(book, category, admin, "test");
        NtrlocPrincipal viewer = user();
        roles.viewer(book().id()).categories(category).properties(titleId())
                .binaryLink(RoleBinaryLink.of(perspectiveId("scans"), List.of())).grantToUser(viewer.id());

        ProjectedItem projected = entityRead.project(new ItemProjectionSpec(bookName, book), BASE_URL, viewer).orElseThrow();

        assertThat(projected.binaries()).containsOnlyKeys("scans");
        assertThat(projected.binaries().get("scans").getFirst().link().properties()).as("page isn't in the role").isEmpty();
    }

    @Test
    void theBinariesAnItemHolds_canBeCountedByBinaryLink_withoutReadingThem() throws Exception {
        UUID book = createBook();
        attach(book, "cover", upload(), Map.of("caption", "First edition"));
        attach(book, "scans", upload(), Map.of("page", 1));
        attach(book, "scans", upload(), Map.of("page", 2));

        ProjectedItem projected = entityRead.project(binaryCounts(book), BASE_URL, admin).orElseThrow();

        assertThat(projected.aggregates()).isEqualTo(Map.of("binaryCounts", Map.of("cover", 1, "scans", 2)));
        assertThat(projected.binaries()).isEmpty();
    }

    @Test
    void aViewer_countsOnlyTheBinaryLinksItsRoleReads() throws Exception {
        UUID book = createBook();
        attach(book, "cover", upload(), Map.of("caption", "First edition"));
        attach(book, "scans", upload(), Map.of("page", 1));
        UUID category = roles.category(book().id());
        categoryAssignment.addItemCategory(book, category, admin, "test");
        NtrlocPrincipal viewer = user();
        roles.viewer(book().id()).categories(category).properties(titleId())
                .binaryLink(RoleBinaryLink.of(perspectiveId("scans"), List.of())).grantToUser(viewer.id());

        ProjectedItem projected = entityRead.project(binaryCounts(book), BASE_URL, viewer).orElseThrow();

        assertThat(projected.aggregates()).isEqualTo(Map.of("binaryCounts", Map.of("scans", 1)));
    }

    @Test
    void aBinaryLinksFilter_combinesConditions_andItsLinksSortByWhenTheyWereMade() throws Exception {
        UUID book = createBook();
        UUID first = upload();
        UUID second = upload();
        UUID third = upload();
        UUID unpaged = upload();
        attach(book, "scans", first, Map.of("page", 1));
        attach(book, "scans", second, Map.of("page", 2));
        attach(book, "scans", third, Map.of("page", 3));
        attach(book, "scans", unpaged, Map.of());

        // Paged, and either the first page or not the second: pages 1 and 3, newest first.
        Predicate pagedButNotTheSecond = new AndPredicate(List.of(new PropertyExistencePredicate("page"),
                new OrPredicate(List.of(new PropertyValuePredicate("page", Operator.EQUALS, "1"),
                        new NotPredicate(new PropertyValuePredicate("page", Operator.EQUALS, "2"))))));

        assertThat(scans(book, new ItemBinaryLinkProjectionSpec(pagedButNotTheSecond, "createdDate", "DESC", null, null, null)))
                .containsExactly(third, first);
        assertThat(scans(book, new ItemBinaryLinkProjectionSpec(null, null, "ASC", null, null, null)))
                .containsExactly(first, second, third, unpaged);
    }

    @Test
    void aBinaryLinksControls_mustNameItsPropertiesAndAValidLimit() {
        UUID book = createBook();

        assertThatThrownBy(() -> scans(book, new ItemBinaryLinkProjectionSpec(null, null, null, -1, null, null)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("A binary link limit can't be negative");
        assertThatThrownBy(() -> scans(book, new ItemBinaryLinkProjectionSpec(new PropertyExistencePredicate("caption"), null, null, null, null, null)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("Binary link 'scans' has no property 'caption'");
        assertThatThrownBy(() -> scans(book, new ItemBinaryLinkProjectionSpec(null, "caption", null, null, null, null)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("has no property 'caption'");
    }

    /** The binaries the book holds through scans, as the spec projects them, in order. */
    private List<UUID> scans(UUID book, ItemBinaryLinkProjectionSpec spec) {
        return entityRead.project(new ItemProjectionSpec(bookName, book, null, null, null, null, null, Map.of("scans", spec)), BASE_URL, admin)
                .orElseThrow().binaries().get("scans").stream().map(link -> link.binary().binaryId()).toList();
    }

    @Test
    void aBinaryLinkNamed_mustBeOnTheType() {
        UUID book = createBook();

        assertThatThrownBy(() -> entityRead.project(new ItemProjectionSpec(bookName, book, null, null, null, null, null,
                Map.of("poster", ItemBinaryLinkProjectionSpec.ALL)), BASE_URL, admin))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("No binary link 'poster' here");
    }

    @Test
    void aBinarysLinkedItems_areThoseTheCallerMaySeeHoldingIt() throws Exception {
        UUID image = upload();
        UUID dune = createBook();
        UUID emma = createBook();
        attach(dune, "cover", image, Map.of());
        attach(emma, "scans", image, Map.of("page", 4));
        UUID category = roles.category(book().id());
        categoryAssignment.addItemCategory(dune, category, admin, "test");
        categoryAssignment.addItemCategory(emma, category, admin, "test");
        NtrlocPrincipal viewer = user();
        roles.viewer(book().id()).categories(category).properties(titleId())
                .binaryLink(RoleBinaryLink.of(perspectiveId("cover"), List.of())).grantToUser(viewer.id());

        LinkedItemsResult all = entityRead.linkedItems(new LinkedItemsSpec(image, null, null, null, null), admin);
        assertThat(all.totalCount()).isEqualTo(2);
        assertThat(all.items()).extracting(LinkedItemsResult.LinkedItem::itemId, LinkedItemsResult.LinkedItem::binaryLink)
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple(dune, "cover"), org.assertj.core.groups.Tuple.tuple(emma, "scans"));
        assertThat(entityRead.linkedItems(new LinkedItemsSpec(image, "scans", bookName, null, null), admin).items())
                .extracting(LinkedItemsResult.LinkedItem::itemId).containsExactly(emma);

        LinkedItemsResult seen = entityRead.linkedItems(new LinkedItemsSpec(image, null, null, null, null), viewer);
        assertThat(seen.totalCount()).isOne();
        assertThat(seen.items()).extracting(LinkedItemsResult.LinkedItem::itemId).containsExactly(dune);
        assertThat(seen.items().getFirst().displayLabel()).isNotBlank();
    }

    @Test
    void theBinariesACallerCouldAttach_areThoseHeldWhereTheyMaySee_ofTheTypeTheBinaryLinkAccepts() throws Exception {
        UUID image = upload();
        UUID notes = binaryWrite.store(BinaryProvenance.uploadedBy(admin.id()),
                new ByteArrayInputStream(("notes " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8)));
        UUID dune = createBook();
        UUID emma = createBook();
        processor.process(new MutationRequest(List.of(), List.of(), List.of(
                new BinaryLinkCreateMutation(new ExistingItemReference(dune), "cover", new IdBinaryReference(image), Map.of()),
                new BinaryLinkCreateMutation(new ExistingItemReference(emma), "scans", new IdBinaryReference(notes), Map.of())), null), admin);

        assertThat(attachable("scans", admin)).contains(notes, image);
        assertThat(attachable("cover", admin)).as("cover takes images only").contains(image).doesNotContain(notes);

        attach(emma, "scans", image, Map.of());
        assertThat(attachable("scans", admin)).as("each binary once, however many hold it").doesNotHaveDuplicates();
        var firstOnly = entityRead.attachableBinaries(new AttachableBinariesSpec(bookName, "scans", null, 1), BASE_URL, admin);
        assertThat(firstOnly.binaries()).hasSize(1);
        assertThat(firstOnly.binaries().getFirst().binaryId()).as("newest first").isEqualTo(image);
        assertThat(firstOnly.more()).isTrue();

        UUID category = roles.category(book().id());
        categoryAssignment.addItemCategory(dune, category, admin, "test");
        categoryAssignment.addItemCategory(emma, category, admin, "test");
        NtrlocPrincipal viewer = user();
        roles.viewer(book().id()).categories(category).properties(titleId())
                .binaryLink(RoleBinaryLink.of(perspectiveId("scans"), List.of())).grantToUser(viewer.id());
        assertThat(attachable("scans", viewer)).as("only what the viewer sees held, through scans")
                .containsExactlyInAnyOrder(notes, image);

        UUID theirs = binaryWrite.store(BinaryProvenance.uploadedBy(viewer.id()), content());
        assertThat(attachable("scans", viewer)).as("and what they uploaded, held or not").containsExactlyInAnyOrder(notes, image, theirs);
    }

    @Test
    void anItemsEdit_saysWhatTheReaderMayDoWithEachBinaryLink() {
        UUID book = createBook();
        UUID category = roles.category(book().id());
        categoryAssignment.addItemCategory(book, category, admin, "test");
        NtrlocPrincipal editor = user();
        roles.editor(book().id()).categories(category).properties(titleId())
                .binaryLink(new RoleBinaryLink(perspectiveId("scans"), true, true, false, List.of(RoleProperty.property(pageId())), List.of()))
                .grantToUser(editor.id());

        var edit = entityRead.project(new ItemProjectionSpec(bookName, book), BASE_URL, editor).orElseThrow().edit();

        assertThat(edit.binaryLinks()).containsOnlyKeys("scans");
        assertThat(edit.binaryLinks().get("scans")).isEqualTo(new ItemEdit.BinaryLink(true, false, List.of("page")));
        assertThat(entityRead.project(new ItemProjectionSpec(bookName, book), BASE_URL, admin).orElseThrow().edit().binaryLinks())
                .containsEntry("cover", new ItemEdit.BinaryLink(true, true, List.of("caption")));
    }

    private List<UUID> attachable(String binaryLink, NtrlocPrincipal principal) {
        return entityRead.attachableBinaries(new AttachableBinariesSpec(bookName, binaryLink, null, null), BASE_URL, principal)
                .binaries().stream().map(ProjectedBinary::binaryId).toList();
    }

    private UUID pageId() {
        UUID linkId = book().binaryLinks().get("scans").linkId();
        return schemaService.getAdminSchema().binaryLinks().stream().filter(l -> l.id().equals(linkId)).findFirst().orElseThrow()
                .properties().getFirst().id();
    }

    private static CreatePropertyDefinitionMutation property(String name, PropertyType type) {
        return new CreatePropertyDefinitionMutation(name, "d", type, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false);
    }

    private UUID createBook() {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, bookName, Map.of("title", "Dune"))), List.of()), admin)
                .items().getFirst().itemId();
    }

    /** The book with its binaries counted, and none read. */
    private ItemProjectionSpec binaryCounts(UUID book) {
        return new ItemProjectionSpec(bookName, book, Map.of(), null, null, null, null, Map.of(),
                Map.of("binaryCounts", new GroupedBinaryLinkCountSpec()));
    }

    private void attach(UUID book, String binaryLink, UUID binary, Map<String, Object> properties) {
        processor.process(new MutationRequest(List.of(), List.of(),
                List.of(new BinaryLinkCreateMutation(new ExistingItemReference(book), binaryLink, new IdBinaryReference(binary), properties)), null), admin);
    }

    private NtrlocPrincipal user() {
        var user = userStore.createUser("User", "ibp-" + UUID.randomUUID() + "@example.com", false);
        return TestPrincipals.of(user.id(), "User", user.email(), Set.of(), false);
    }

    private UUID upload() throws Exception {
        return binaryWrite.store(BinaryProvenance.uploadedBy(admin.id()), content());
    }

    private static ByteArrayInputStream content() {
        byte[] tail = UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[PNG.length + tail.length];
        System.arraycopy(PNG, 0, bytes, 0, PNG.length);
        System.arraycopy(tail, 0, bytes, PNG.length, tail.length);
        return new ByteArrayInputStream(bytes);
    }

    private AdminItemDefinitionView book() {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(bookName)).findFirst().orElseThrow();
    }

    private UUID titleId() {
        return book().properties().stream().filter(p -> p.name().equals("title")).findFirst().orElseThrow().id();
    }

    private UUID perspectiveId(String binaryLink) {
        return book().binaryLinks().get(binaryLink).id();
    }
}
