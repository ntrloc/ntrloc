/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkMutationResult;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.FileBinaryReference;
import org.ntrloc.graph.inventory.item.mutation.lang.IdBinaryReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationOperation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.role.Role.RoleBinaryLink;
import org.ntrloc.graph.inventory.binary.BinaryProvenance;
import org.ntrloc.graph.inventory.binary.BinaryReadService;
import org.ntrloc.graph.inventory.binary.BinaryWriteService;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterRecord;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.exchange.inbound.LentBinaryLink;
import org.ntrloc.graph.peering.LentKind;
import org.ntrloc.graph.peering.exchange.inbound.ProxyReceiver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Items hold binaries through binary links, written as item changes: an uploaded binary of the type or trait the binary
 * link takes, with the link's properties, as many as it allows, under the principal's roles.
 */
class BinaryLinkMutationIntegrationTest extends AbstractIntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n',
            0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0};
    private static final byte[] MP4 = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0x02, 0, 'i', 's', 'o', 'm', 'm', 'p', '4', '1'};

    @Autowired private SchemaService schemaService;
    @Autowired private MutationRequestProcessor processor;
    @Autowired private BinaryWriteService binaryWrite;
    @Autowired private BinaryReadService binaryRead;
    @Autowired private BinaryLinkRegisterReader binaryLinks;
    @Autowired private UserStore userStore;
    @Autowired private TestRoles roles;
    @Autowired private ManualCategoryAssignmentService categoryAssignment;
    @Autowired private ProxyReceiver proxies;

    private String bookName;
    private AdminBinaryLinkPerspectiveView cover;
    private AdminBinaryLinkPerspectiveView scans;
    private NtrlocPrincipal admin;

    @BeforeEach
    void booksWithCoversAndScans() {
        bookName = "Book" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(bookName, "d", List.of(new CreatePropertyDefinitionMutation(
                "title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)), null, false, null)));
        UUID bookId = book().id();
        schemaService.applyMutations(List.of(
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(bookId, null, "cover", "d", 0, 1, "image"),
                        List.of(new CreatePropertyDefinitionMutation("caption", "d", PropertyType.STRING, PropertyCardinality.SINGLE,
                                PropertyUsage.OPTIONAL, false)), List.of()),
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(bookId, null, "scans", "d", 0, 3, null),
                        List.of(), List.of())));
        cover = book().binaryLinks().get("cover");
        scans = book().binaryLinks().get("scans");
        var adminUser = userStore.createUser("Admin", "blm-admin-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(adminUser.id(), "Admin", adminUser.email(), Set.of(), true);
    }

    @Test
    void aNewBook_holdsAnUploadedImage_asItsCover_withTheLinksPropertiesAndFilename() throws Exception {
        UUID image = upload(PNG);

        MutationResponse response = processor.process(new MutationRequest(
                List.of(new ItemCreateMutation("b", bookName, Map.of("title", "Dune"))), List.of(),
                List.of(new BinaryLinkCreateMutation(new NewItemReference("b"), "cover", new IdBinaryReference(image), Map.of("caption", "First edition"))), null), admin);

        UUID book = response.items().getFirst().itemId();
        BinaryLinkRegisterRecord link = binaryLinks.ofItem(book).getFirst();
        assertThat(response.binaryLinks()).extracting(BinaryLinkMutationResult::linkId).containsExactly(link.linkId());
        assertThat(link.binaryId()).isEqualTo(image);
        assertThat(link.perspectiveId()).isEqualTo(cover.id());
        assertThat(link.properties()).containsOnly(Map.entry(captionId(), "First edition"));
    }

    @Test
    void aBinaryLink_takesOnlyTheBinariesItAccepts_andOnlyOriginals() throws Exception {
        UUID book = createBook();
        UUID video = upload(MP4);
        UUID image = upload(PNG);
        UUID thumbnail = binaryWrite.store(new BinaryProvenance.MadeBySystem("test tool", null, null, Map.of(), image), content(PNG));

        refused(attach(book, "cover", video), "'cover' takes a binary of 'image', not 'video'");
        refused(attach(book, "cover", thumbnail), "This binary was made from another; an item holds the original");
        refused(attach(book, "poster", image), "has no binary link 'poster'");
        refused(attach(book, "cover", UUID.randomUUID()), "Unknown binary");
    }

    @Test
    void anItem_holdsNoMoreThanABinaryLinkAllows() throws Exception {
        UUID book = createBook();
        processor.process(attach(book, "cover", upload(PNG)), admin);

        refused(attach(book, "cover", upload(PNG)), "'cover' holds at most 1 binary; this would make 2");
        assertThat(binaryLinks.ofItem(book)).hasSize(1);
    }

    @Test
    void aBinaryLinksProperties_change_andTheLinkGoes_leavingTheBinary() throws Exception {
        UUID book = createBook();
        UUID image = upload(PNG);
        UUID link = processor.process(attach(book, "cover", image), admin).binaryLinks().getFirst().linkId();

        processor.process(binaryLinkChange(new BinaryLinkUpdateMutation(link, Map.of("caption", "Reissue"))), admin);
        assertThat(binaryLinks.find(link).orElseThrow().properties()).containsOnly(Map.entry(captionId(), "Reissue"));

        processor.process(binaryLinkChange(new BinaryLinkDeleteMutation(link)), admin);
        assertThat(binaryLinks.ofItem(book)).isEmpty();
        assertThat(binaryRead.binary(image)).isPresent();
    }

    @Test
    void replacingACover_withTheSameImage_inOneRequest_leavesTheBookHoldingIt() throws Exception {
        UUID book = createBook();
        UUID image = upload(PNG);
        UUID old = processor.process(attach(book, "cover", image), admin).binaryLinks().getFirst().linkId();

        MutationResponse response = processor.process(new MutationRequest(List.of(), List.of(), List.of(
                new BinaryLinkDeleteMutation(old),
                new BinaryLinkCreateMutation(new ExistingItemReference(book), "cover", new IdBinaryReference(image), Map.of())), null), admin);

        UUID replacement = response.binaryLinks().get(1).linkId();
        assertThat(binaryLinks.ofItem(book)).extracting(BinaryLinkRegisterRecord::linkId, BinaryLinkRegisterRecord::binaryId)
                .containsExactly(tuple(replacement, image));
    }

    @Test
    void attachingTheCoverABookAlreadyHas_isAnUpsert_ofTheLinkItHas() throws Exception {
        UUID book = createBook();
        UUID image = upload(PNG);
        UUID link = processor.process(attach(book, "cover", image), admin).binaryLinks().getFirst().linkId();

        MutationResponse response = processor.process(binaryLinkChange(
                new BinaryLinkCreateMutation(new ExistingItemReference(book), "cover", new IdBinaryReference(image), Map.of("caption", "Reissue"))), admin);

        assertThat(response.binaryLinks()).extracting(BinaryLinkMutationResult::linkId, BinaryLinkMutationResult::operation)
                .containsExactly(tuple(link, MutationOperation.CREATE));
        assertThat(binaryLinks.ofItem(book)).extracting(BinaryLinkRegisterRecord::linkId).containsExactly(link);
        assertThat(binaryLinks.find(link).orElseThrow().properties()).containsOnly(Map.entry(captionId(), "Reissue"));
    }

    @Test
    void anItemsBinaryLinks_stayWithItThroughItsChanges_andGoWithIt() throws Exception {
        UUID book = createBook();
        UUID image = upload(PNG);
        processor.process(new MutationRequest(List.of(new ItemUpdateMutation(book, Map.of("title", "Dune Messiah"))), List.of(),
                List.of(new BinaryLinkCreateMutation(new ExistingItemReference(book), "cover", new IdBinaryReference(image), Map.of())), null), admin);
        processor.process(new MutationRequest(List.of(new ItemUpdateMutation(book, Map.of("title", "Children of Dune"))), List.of()), admin);

        assertThat(binaryLinks.ofItem(book)).extracting(BinaryLinkRegisterRecord::binaryId).containsExactly(image);

        processor.process(new MutationRequest(List.of(new ItemDeleteMutation(book)), List.of()), admin);
        assertThat(binaryLinks.ofItem(book)).isEmpty();
        assertThat(binaryRead.binary(image)).isPresent();
    }

    @Test
    void anEditor_attachesAndDetaches_asItsRoleSays() throws Exception {
        UUID book = createBook();
        UUID category = roles.category(book().id());
        categoryAssignment.addItemCategory(book, category, admin, "test");
        NtrlocPrincipal editor = user();
        roles.editor(book().id()).categories(category)
                .binaryLink(new RoleBinaryLink(scans.id(), true, false, false, List.of(), List.of())).grantToUser(editor.id());

        UUID link = processor.process(attach(book, "scans", uploadAs(editor, PNG)), editor).binaryLinks().getFirst().linkId();

        UUID anotherImage = uploadAs(editor, PNG);
        assertThatThrownBy(() -> processor.process(attach(book, "cover", anotherImage), editor)).isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().contains("Not permitted to attach this binary")));
        assertThatThrownBy(() -> processor.process(binaryLinkChange(new BinaryLinkDeleteMutation(link)), editor))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().contains("this role doesn't detach binaries from it")));
    }

    @Test
    void someoneWhoIsntAnAdmin_attachesOnlyBinariesTheyCouldSee() throws Exception {
        UUID book = createBook();
        UUID category = roles.category(book().id());
        categoryAssignment.addItemCategory(book, category, admin, "test");
        NtrlocPrincipal editor = user();
        roles.editor(book().id()).categories(category)
                .binaryLink(new RoleBinaryLink(scans.id(), true, false, false, List.of(), List.of())).grantToUser(editor.id());
        UUID adminsUpload = upload(PNG);

        refusedFor(editor, attach(book, "scans", adminsUpload), "Unknown binary: " + adminsUpload);

        UUID otherBook = createBook();
        categoryAssignment.addItemCategory(otherBook, category, admin, "test");
        processor.process(attach(otherBook, "scans", adminsUpload), admin);
        roles.viewer(book().id()).categories(category).binaryLink(RoleBinaryLink.of(scans.id(), List.of())).grantToUser(editor.id());
        assertThat(processor.process(attach(book, "scans", adminsUpload), editor).binaryLinks()).as("now held where they see it").hasSize(1);
    }

    @Test
    void aCreator_attachesOnlyThroughTheBinaryLinksItsRoleIncludes() throws Exception {
        NtrlocPrincipal creator = user();
        roles.creator(book().id()).properties(titleId())
                .binaryLink(RoleBinaryLink.of(scans.id(), List.of())).grantToUser(creator.id());

        MutationResponse made = processor.process(new MutationRequest(List.of(new ItemCreateMutation("b", bookName, Map.of("title", "Dune"))),
                List.of(), List.of(new BinaryLinkCreateMutation(new NewItemReference("b"), "scans", new IdBinaryReference(uploadAs(creator, PNG)), Map.of())), null), creator);
        assertThat(made.binaryLinks()).hasSize(1);

        UUID image = uploadAs(creator, PNG);
        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(new ItemCreateMutation("b", bookName, Map.of("title", "Dune"))),
                List.of(), List.of(new BinaryLinkCreateMutation(new NewItemReference("b"), "cover", new IdBinaryReference(image), Map.of())), null), creator))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().contains("binaries through 'cover' aren't permitted when creating")));
    }

    @Test
    void aBinaryLinksLimits_changeOnlyWhereItemsAlreadyMeetThem() throws Exception {
        UUID book = createBook();
        processor.process(attach(book, "scans", upload(PNG)), admin);
        processor.process(attach(book, "scans", upload(PNG)), admin);

        assertThatThrownBy(() -> schemaService.applyMutations(List.of(
                new UpdateBinaryLinkPerspectiveDefinitionMutation(scans.id(), "scans", "d", 0, 1, null))))
                .hasMessageContaining("can't hold at most 1: an item holds 2");
        assertThatThrownBy(() -> schemaService.applyMutations(List.of(
                new UpdateBinaryLinkPerspectiveDefinitionMutation(scans.id(), "scans", "d", 0, 3, "video"))))
                .hasMessageContaining("can't take only 'video'");

        schemaService.applyMutations(List.of(new UpdateBinaryLinkPerspectiveDefinitionMutation(scans.id(), "scans", "d", 0, 2, "image")));
        assertThat(book().binaryLinks().get("scans").maxCardinality()).isEqualTo(2);
    }

    @Test
    void aFileYetToBeUploaded_meetsABinaryLinksMinimum_whenChecked_butIsntAttachedUntilItIs() {
        schemaService.applyMutations(List.of(new UpdateBinaryLinkPerspectiveDefinitionMutation(cover.id(), "cover", "d", 1, 1, "image")));
        ItemCreateMutation dune = new ItemCreateMutation("b", bookName, Map.of("title", "Dune"));
        MutationRequest withoutACover = new MutationRequest(List.of(dune), List.of());
        MutationRequest withAFileToUpload = new MutationRequest(List.of(dune), List.of(), List.of(
                new BinaryLinkCreateMutation(new NewItemReference("b"), "cover", new FileBinaryReference("dune.png"), Map.of())), null);

        assertThat(processor.validate(withoutACover, admin).ready()).isFalse();
        assertThat(processor.validate(withAFileToUpload, admin).ready()).isTrue();
        refused(withAFileToUpload, "'dune.png' isn't uploaded yet: upload it, then attach it by id");
    }

    private MutationRequest attach(UUID book, String binaryLink, UUID binary) {
        return binaryLinkChange(new BinaryLinkCreateMutation(new ExistingItemReference(book), binaryLink, new IdBinaryReference(binary), Map.of()));
    }

    private static MutationRequest binaryLinkChange(BinaryLinkMutation mutation) {
        return new MutationRequest(List.of(), List.of(), List.of(mutation), null);
    }

    @Test
    void aBinaryLinkMutation_saysWhatItCantFind() throws Exception {
        UUID image = upload(PNG);
        UUID book = createBook();

        refused(attach(UUID.randomUUID(), "cover", image), "Unknown item");
        refused(new MutationRequest(List.of(), List.of(), List.of(new BinaryLinkCreateMutation(new NewItemReference("nobody"), "cover", new IdBinaryReference(image),
                Map.of())), null), "Unknown item");
        refused(new MutationRequest(List.of(new ItemDeleteMutation(book)), List.of(), List.of(new BinaryLinkCreateMutation(
                new ExistingItemReference(book), "cover", new IdBinaryReference(image), Map.of())), null), "The item is deleted in this request");
        refused(binaryLinkChange(new BinaryLinkUpdateMutation(UUID.randomUUID(), Map.of("caption", "x"))), "Unknown binary link");
        refused(binaryLinkChange(new BinaryLinkDeleteMutation(UUID.randomUUID())), "Unknown binary link");
    }

    @Test
    void aProxysBinaries_andTheBinaryLinksReceivedForIt_changeOnlyAtItsSource() throws Exception {
        String source = "source-" + UUID.randomUUID();
        UUID lentType = proxies.receiveLentType(new ForeignOrigin(source, UUID.randomUUID()), new CreateItemDefinitionMutation(
                "LentBook" + UUID.randomUUID().toString().replace("-", ""), "lent", List.of(), null, false, null), LentKind.MATERIALIZED);
        assertThat(proxies.lendBinaryLinks(lentType, List.of(new LentBinaryLink("cover", "d", 0, 1, null)), "cover", admin))
                .anyMatch(change -> change.endsWith(": binary link cover added")).anyMatch(change -> change.endsWith("shown by its cover"));
        ForeignOrigin item = new ForeignOrigin(source, UUID.randomUUID());
        UUID proxy = proxies.receive(item, lentType, Map.of(), admin);
        UUID received = proxies.receiveBinaryLink(new ForeignOrigin(source, UUID.randomUUID()), item, "cover", upload(PNG), admin);

        refused(attach(proxy, "cover", upload(PNG)), "This item is from source '" + source + "'");
        refused(binaryLinkChange(new BinaryLinkUpdateMutation(received, Map.of())), "This binary link is from source '" + source + "'");
        refused(binaryLinkChange(new BinaryLinkDeleteMutation(received)), "This binary link is from source '" + source + "'");

        // Not shown by it any more, then not lent at all.
        assertThat(proxies.lendBinaryLinks(lentType, List.of(new LentBinaryLink("cover", "d", 0, 1, null)), null, admin))
                .anyMatch(change -> change.endsWith(": no display binary"));
        assertThat(proxies.lendBinaryLinks(lentType, List.of(), null, admin))
                .anyMatch(change -> change.endsWith(": binary link cover removed"));
        assertThat(binaryLinks.ofItem(proxy)).isEmpty();
    }

    private void refused(MutationRequest request, String message) {
        refusedFor(admin, request, message);
    }

    private void refusedFor(NtrlocPrincipal principal, MutationRequest request, String message) {
        assertThatThrownBy(() -> processor.process(request, principal)).isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors()).anyMatch(err -> err.message().contains(message)));
    }

    private UUID createBook() {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, bookName, Map.of("title", "Dune"))), List.of()), admin)
                .items().getFirst().itemId();
    }

    private NtrlocPrincipal user() {
        var user = userStore.createUser("User", "blm-" + UUID.randomUUID() + "@example.com", false);
        return TestPrincipals.of(user.id(), "User", user.email(), Set.of(), false);
    }

    private UUID upload(byte[] header) throws Exception {
        return uploadAs(admin, header);
    }

    private UUID uploadAs(NtrlocPrincipal uploader, byte[] header) throws Exception {
        return binaryWrite.store(BinaryProvenance.uploadedBy(uploader.id()), content(header));
    }

    private static ByteArrayInputStream content(byte[] header) {
        byte[] tail = UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[header.length + tail.length];
        System.arraycopy(header, 0, bytes, 0, header.length);
        System.arraycopy(tail, 0, bytes, header.length, tail.length);
        return new ByteArrayInputStream(bytes);
    }

    private AdminItemDefinitionView book() {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(bookName)).findFirst().orElseThrow();
    }

    private UUID titleId() {
        return book().properties().stream().filter(p -> p.name().equals("title")).findFirst().orElseThrow().id();
    }

    private UUID captionId() {
        return schemaService.getAdminSchema().binaryLinks().stream().filter(l -> l.id().equals(cover.linkId())).findFirst().orElseThrow()
                .properties().getFirst().id();
    }
}
