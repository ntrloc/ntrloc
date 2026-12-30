/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.role.Role.RoleBinaryLink;
import org.ntrloc.graph.inventory.binary.BinaryProvenance;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binary content is fetched through the item holding it and the binary link it's held through, with the item's and the
 * link's rights; a binary made from it, through the same path; an upload no item holds, by its uploader only. What
 * isn't there and what the caller may not see are both not found.
 */
class BinaryContentIntegrationTest extends AbstractIntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n',
            0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0};

    @Autowired private SchemaService schemaService;
    @Autowired private MutationRequestProcessor processor;
    @Autowired private BinaryWriteService binaryWrite;
    @Autowired private UserStore userStore;
    @Autowired private TestRoles roles;
    @Autowired private ManualCategoryAssignmentService categoryAssignment;
    @Autowired private WebTestClient webTestClient;

    private String bookName;
    private NtrlocPrincipal admin;
    private UUID book;
    private UUID image;
    private byte[] imageBytes;
    private UUID link;

    @BeforeEach
    void aBookWithACover() throws Exception {
        bookName = "Book" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(bookName, "d", List.of(new CreatePropertyDefinitionMutation(
                "title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)), null, false, null)));
        schemaService.applyMutations(List.of(new CreateBinaryLinkDefinitionMutation(
                new CreateBinaryLinkPerspectiveDefinitionMutation(type().id(), null, "cover", "d", 0, 1, null), List.of(), List.of())));
        var adminUser = userStore.createUser("Admin", "content-admin-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(adminUser.id(), "Admin", adminUser.email(), Set.of(), true);
        book = processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, bookName, Map.of("title", "Dune"))), List.of()), admin)
                .items().getFirst().itemId();
        imageBytes = image();
        image = binaryWrite.store(BinaryProvenance.uploadedBy(admin.id()), new ByteArrayInputStream(imageBytes));
        link = processor.process(new MutationRequest(List.of(), List.of(),
                List.of(new BinaryLinkCreateMutation(new ExistingItemReference(book), "cover", new IdBinaryReference(image), Map.of())), null), admin)
                .binaryLinks().getFirst().linkId();
    }

    @Test
    void theHeldBinary_isFetchedThroughItsItemAndLink_checkedAgainEachTime() {
        String path = "/api/items/" + book + "/binary-links/" + link + "/content";

        var fetched = get(path, admin).expectStatus().isOk()
                .expectHeader().cacheControl(org.springframework.http.CacheControl.noCache().cachePrivate())
                .expectBody(byte[].class).returnResult();
        assertThat(fetched.getResponseBody()).isEqualTo(imageBytes);

        String etag = fetched.getResponseHeaders().getETag();
        webTestClient.get().uri(path).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(admin.email()))
                .header(HttpHeaders.IF_NONE_MATCH, etag).exchange().expectStatus().isNotModified();
    }

    @Test
    void oneByteRange_isServedAsPartialContent_andAnythingElseAsTheWhole() {
        String path = "/api/items/" + book + "/binary-links/" + link + "/content";
        int length = imageBytes.length;
        String etag = get(path, admin).expectStatus().isOk().expectHeader().valueEquals(HttpHeaders.ACCEPT_RANGES, "bytes")
                .returnResult(byte[].class).getResponseHeaders().getETag();

        ranged(path, "bytes=8-15", null).expectStatus().isEqualTo(206)
                .expectHeader().valueEquals(HttpHeaders.CONTENT_RANGE, "bytes 8-15/" + length)
                .expectBody(byte[].class).isEqualTo(Arrays.copyOfRange(imageBytes, 8, 16));
        ranged(path, "bytes=-4", null).expectStatus().isEqualTo(206)
                .expectBody(byte[].class).isEqualTo(Arrays.copyOfRange(imageBytes, length - 4, length));
        ranged(path, "bytes=60-", etag).expectStatus().isEqualTo(206)
                .expectHeader().valueEquals(HttpHeaders.CONTENT_RANGE, "bytes 60-%d/%d".formatted(length - 1, length))
                .expectBody(byte[].class).isEqualTo(Arrays.copyOfRange(imageBytes, 60, length));

        ranged(path, "bytes=" + length + "-", null).expectStatus().isEqualTo(416)
                .expectHeader().valueEquals(HttpHeaders.CONTENT_RANGE, "bytes */" + length);
        ranged(path, "bytes=0-3,8-15", null).expectStatus().isOk().expectBody(byte[].class).isEqualTo(imageBytes);
        ranged(path, "bytes=8-15", "\"some other version\"").expectStatus().isOk().expectBody(byte[].class).isEqualTo(imageBytes);
        ranged(path, "lines=1-2", null).expectStatus().isOk().expectBody(byte[].class).isEqualTo(imageBytes);
    }

    @Test
    void aBinaryMadeFromIt_isFetchedThroughTheSamePath_butNotAnUnrelatedOne() throws Exception {
        UUID thumbnail = binaryWrite.store(new BinaryProvenance.MadeBySystem("test tool", null, null, Map.of(), image),
                new ByteArrayInputStream(image()));
        binaryWrite.link(image, "imageConversions", thumbnail, Map.of());
        UUID unrelated = binaryWrite.store(BinaryProvenance.uploadedBy(admin.id()), new ByteArrayInputStream(image()));

        get("/api/items/" + book + "/binary-links/" + link + "/binaries/" + thumbnail + "/content", admin).expectStatus().isOk();
        get("/api/items/" + book + "/binary-links/" + link + "/binaries/" + unrelated + "/content", admin).expectStatus().isNotFound();
    }

    @Test
    void aViewer_fetchesItOnlyWhereTheirRoleReadsTheBinaryLink() {
        UUID category = roles.category(type().id());
        categoryAssignment.addItemCategory(book, category, admin, "test");
        NtrlocPrincipal plain = user();
        NtrlocPrincipal seeing = user();
        roles.viewer(type().id()).categories(category).grantToUser(plain.id());
        roles.viewer(type().id()).categories(category).binaryLink(RoleBinaryLink.of(type().binaryLinks().get("cover").id(), List.of()))
                .grantToUser(seeing.id());
        String path = "/api/items/" + book + "/binary-links/" + link + "/content";

        get(path, plain).expectStatus().isNotFound();
        get(path, seeing).expectStatus().isOk();
        get("/api/items/" + UUID.randomUUID() + "/binary-links/" + link + "/content", seeing).expectStatus().isNotFound();
    }

    @Test
    void anUpload_isFetchedByItsUploaderOnly_andNoBinaryByBareId() throws Exception {
        NtrlocPrincipal uploader = user();
        NtrlocPrincipal someoneElse = user();
        UUID upload = binaryWrite.store(BinaryProvenance.uploadedBy(uploader.id()), new ByteArrayInputStream(image()));

        get("/api/binary/uploads/" + upload + "/content", uploader).expectStatus().isOk();
        get("/api/binary/uploads/" + upload + "/content", someoneElse).expectStatus().isNotFound();
        get("/api/binary/" + image, admin).expectStatus().isNotFound();
    }

    private WebTestClient.ResponseSpec get(String path, NtrlocPrincipal principal) {
        return webTestClient.get().uri(path).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(principal.email())).exchange();
    }

    private WebTestClient.ResponseSpec ranged(String path, String range, String ifRange) {
        var request = webTestClient.get().uri(path).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(admin.email()))
                .header(HttpHeaders.RANGE, range);
        if (ifRange != null) request = request.header(HttpHeaders.IF_RANGE, ifRange);
        return request.exchange();
    }

    private NtrlocPrincipal user() {
        var user = userStore.createUser("Viewer", "content-" + UUID.randomUUID() + "@example.com", false);
        return TestPrincipals.of(user.id(), "Viewer", user.email(), Set.of(), false);
    }

    private static byte[] image() {
        byte[] tail = UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8);
        byte[] bytes = Arrays.copyOf(PNG, PNG.length + tail.length);
        System.arraycopy(tail, 0, bytes, PNG.length, tail.length);
        return bytes;
    }

    private AdminItemDefinitionView type() {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(bookName)).findFirst().orElseThrow();
    }
}
