/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.ui.UiTestData.property;
import static org.ntrloc.ui.UiTestData.propertyId;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.ntrloc.graph.inventory.binary.BinaryProvenance;
import org.ntrloc.graph.inventory.binary.BinaryWriteService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.IdBinaryReference;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The item pane's Binaries tab, end to end: an admin reads what an item holds through each of its type's binary links,
 * then, editing, changes a held binary's link properties, detaches it, and attaches others -- one already stored, one
 * uploaded from a file -- all saved with the item. Every test makes its own item type, so nothing is shared.
 */
class ItemPaneBinariesUiTest extends AbstractUiIntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n',
            0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0};

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private BinaryWriteService binaryWrite;

    @Autowired
    private MutationRequestProcessor processor;

    private LocalUser admin;
    private String bookType;
    private String title;
    private UUID book;

    @BeforeEach
    void aBookWithACover() throws Exception {
        admin = admin();
        bookType = "UiBinaryBook-" + UUID.randomUUID().toString().substring(0, 8);
        AdminItemDefinitionView type = testData.createItemType(bookType, "title", List.of(property("title", PropertyType.STRING)), List.of());
        schemaService.applyMutations(List.of(
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(type.id(), null, "cover",
                        "UI test fixture", 0, 1, "image"), List.of(property("caption", PropertyType.STRING)), List.of()),
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(type.id(), null, "scans",
                        "UI test fixture", 0, null, null), List.of(property("page", PropertyType.INTEGER)), List.of())));
        title = "Dune " + UUID.randomUUID().toString().substring(0, 8);
        book = testData.createItem(type.id(), Map.of(propertyId(type, "title"), title));
        attach("cover", storedPng(), Map.of("caption", "First edition"));
        openAdminUiAs(admin, "/search");
    }

    @Test
    void eachBinaryLinkShowsWhatTheItemHoldsThroughIt() {
        ItemPanePage item = openBook().openTab("Binaries");

        assertThat(item.binaryLinks()).containsExactly("cover", "scans");
        assertThat(item.heldThrough("cover")).singleElement().asString().startsWith("image/png · ");
        assertThat(item.linkProperties("cover", 0)).containsExactly(Map.entry("caption", "First edition"));
        assertThat(item.heldThrough("scans")).containsExactly("None");
    }

    @Test
    void aHeldBinarysLinkPropertiesAreEditedAndItCanBeDetached() {
        ItemPanePage item = openBook();

        item.edit().openTab("Binaries").typeLinkProperty("cover", 0, "caption", "Book club edition").save();
        assertThat(item.openTab("Binaries").linkProperties("cover", 0)).containsExactly(Map.entry("caption", "Book club edition"));

        item.edit().openTab("Binaries").toggleDetach("cover", 0);
        assertThat(item.markedForDetach("cover", 0)).isTrue();
        item.save();
        assertThat(item.openTab("Binaries").heldThrough("cover")).containsExactly("None");
    }

    @Test
    void aFullBinaryLinkOffersNothingMoreToAttach_untilItsBinaryIsDetached() {
        ItemPanePage item = openBook().edit().openTab("Binaries");
        assertThat(item.canAttach("cover")).as("cover holds at most 1").isFalse();
        assertThat(item.canAttach("scans")).isTrue();

        item.toggleDetach("cover", 0);
        assertThat(item.canAttach("cover")).isTrue();
        item.cancel();
    }

    @Test
    void aStoredBinaryIsAttached_withItsLinkProperties() throws Exception {
        storedPng();
        ItemPanePage item = openBook().edit().openTab("Binaries");
        assertThat(item.storedBinariesOffered("scans")).as("newest first: the upload no item holds").first().asString()
                .startsWith("image/png · ");

        item.chooseStoredBinary("scans", 0).typeLinkProperty("scans", 0, "page", "12").save();

        assertThat(item.openTab("Binaries").heldThrough("scans")).singleElement().asString().startsWith("image/png · ");
        assertThat(item.linkProperties("scans", 0)).containsExactly(Map.entry("page", "12"));
    }

    @Test
    void aFileIsUploadedAndAttachedWhenTheItemIsSaved(@TempDir Path dir) throws Exception {
        Path file = Files.write(dir.resolve("scan.png"), pngBytes());
        ItemPanePage item = openBook().edit().openTab("Binaries").attachFile("scans", file);
        assertThat(item.heldThrough("scans")).containsExactly("scan.png");

        item.typeLinkProperty("scans", 0, "page", "3").save();

        assertThat(item.openTab("Binaries").heldThrough("scans")).singleElement().asString().startsWith("image/png · ");
        assertThat(item.linkProperties("scans", 0)).containsExactly(Map.entry("page", "3"));
    }

    private ItemPanePage openBook() {
        SearchPanePage.openNew(driver).selectItemType(bookType).filter("title", "EQUALS", title).search().openResult(title);
        return ItemPanePage.titled(driver, bookType + ": " + title).awaitLoaded();
    }

    private UUID storedPng() throws Exception {
        return binaryWrite.store(BinaryProvenance.uploadedBy(admin.id()), new ByteArrayInputStream(pngBytes()));
    }

    /** A PNG of its own: the header, then something unique, so no two have the same content. */
    private static byte[] pngBytes() {
        byte[] tail = UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[PNG.length + tail.length];
        System.arraycopy(PNG, 0, bytes, 0, PNG.length);
        System.arraycopy(tail, 0, bytes, PNG.length, tail.length);
        return bytes;
    }

    private void attach(String binaryLink, UUID binary, Map<String, Object> properties) {
        processor.process(new MutationRequest(List.of(), List.of(),
                        List.of(new BinaryLinkCreateMutation(new ExistingItemReference(book), binaryLink, new IdBinaryReference(binary), properties)), null),
                TestPrincipals.of(admin.id(), "UI Test Admin", admin.email(), Set.of(), true));
    }
}
