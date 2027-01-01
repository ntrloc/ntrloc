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
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.inventory.binary.BinaryProvenance;
import org.ntrloc.graph.inventory.binary.BinaryWriteService;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterRecord;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.IdBinaryReference;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.ui.SearchCanvasPage.BinaryNode;
import org.ntrloc.ui.SearchCanvasPage.ItemNode;
import org.ntrloc.ui.SearchCanvasPage.SearchNode;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * An item's binaries on the default UI's search canvas: what it holds through each binary link, each with its link's
 * own properties, shown and previewed; and in edit mode, those properties changed, binaries detached, and more attached
 * (a stored one picked, or a file uploaded when the change is saved) while the binary link has room. Each test has a
 * book type of its own: "cover" (at most one image, with a caption) and "scans" (any number, with a page), and one book,
 * its cover attached, captioned "First edition".
 */
class SearchCanvasBinariesUiTest extends AbstractUiIntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n',
            0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0};
    private static final int DROP_X = 1300;
    private static final int DROP_Y = 200;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private BinaryWriteService binaryWrite;

    @Autowired
    private BinaryLinkRegisterReader binaryLinks;

    @Autowired
    private MutationRequestProcessor processor;

    private final String bookType = "Book-" + UUID.randomUUID().toString().substring(0, 8);
    private final String title = "Dune " + UUID.randomUUID().toString().substring(0, 8);
    private UUID book;
    private UUID cover;
    private SearchCanvasPage canvas;

    @BeforeEach
    void aBookWithACover() throws Exception {
        AdminItemDefinitionView type = testData.createItemType(bookType, "title", List.of(property("title", PropertyType.STRING)), List.of());
        schemaService.applyMutations(List.of(
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(type.id(), null, "cover",
                        "UI test fixture", 0, 1, "image"), List.of(property("caption", PropertyType.STRING)), List.of()),
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(type.id(), null, "scans",
                        "UI test fixture", 0, null, null), List.of(property("page", PropertyType.INTEGER)), List.of())));
        book = testData.createItem(type.id(), Map.of(propertyId(type, "title"), title));
        cover = storedPng();
        attachCover(book, "First edition");
        openDefaultUiAs(admin());
        canvas = SearchCanvasPage.of(driver);
    }

    @Test
    void eachBinaryLink_showsWhatTheItemHoldsThroughIt_withItsOwnProperties() {
        ItemNode node = pullOutBook();

        assertThat(node.heldCount("cover")).isEqualTo(1);
        assertThat(node.heldBox("cover", 1).value("caption")).isEqualTo("First edition");
        assertThat(node.showsBinaryLink("scans")).as("it holds nothing through scans").isFalse();
    }

    @Test
    void aHeldBinarysProperties_areEdited_andItCanBeDetached() {
        ItemNode node = pullOutBook();

        node.edit().heldBox("cover", 1).setField("caption", "Book club edition");
        canvas.save();
        assertThat(held("cover")).singleElement().satisfies(link -> assertThat(link.properties()).containsValue("Book club edition"));

        node.heldBox("cover", 1).remove();
        assertThat(node.heldBox("cover", 1).isRemoved()).isTrue();
        canvas.save();
        assertThat(held("cover")).isEmpty();
    }

    @Test
    void aFullBinaryLink_offersNothingMoreToAttach_untilItsBinaryIsDetached() {
        ItemNode node = pullOutBook().edit();
        assertThat(node.canAttach("cover")).as("cover holds at most 1").isFalse();
        assertThat(node.canAttach("scans")).isTrue();

        node.heldBox("cover", 1).remove();
        assertThat(node.canAttach("cover")).isTrue();
        canvas.discard();
    }

    @Test
    void aStoredBinary_isAttached_withItsLinksProperties() throws Exception {
        UUID scan = storedPng();
        ItemNode node = pullOutBook().edit().chooseStored("scans").setAttachingField("scans", 1, "page", "12");
        canvas.save();

        assertThat(held("scans")).singleElement().satisfies(link -> {
            assertThat(link.binaryId()).as("the newest stored: the one no item holds").isEqualTo(scan);
            assertThat(link.properties().values()).singleElement().satisfies(v -> assertThat(((Number) v).intValue()).isEqualTo(12));
        });
        assertThat(node.heldCount("scans")).isEqualTo(1);
    }

    @Test
    void aFile_isUploadedAndAttached_whenTheChangeIsSaved(@TempDir Path dir) throws Exception {
        ItemNode node = pullOutBook().edit().chooseFile("scans", Files.write(dir.resolve("scan.png"), pngBytes()))
                .setAttachingField("scans", 1, "page", "3");
        canvas.save();

        assertThat(held("scans")).singleElement().satisfies(link ->
                assertThat(link.properties().values()).singleElement().satisfies(v -> assertThat(((Number) v).intValue()).isEqualTo(3)));
        assertThat(node.heldCount("scans")).isEqualTo(1);
    }

    @Test
    void aHeldBinary_isShownOverTheCanvas_untilClosed() {
        pullOutBook().preview("cover", 1);

        assertThat(canvas.previewTitle()).isEqualTo("Preview of " + title + " · cover");
        assertThat(canvas.previewShowsPicture()).isTrue();
        canvas.closePreview();
    }

    @Test
    void aHeldBinary_shownOnTheCanvas_saysWhatItIs_andWhichItemsHoldIt() {
        pullOutBook().preview("cover", 1);
        BinaryNode binary = canvas.showPreviewOnCanvas();

        assertThat(binary.facts()).containsEntry("mime type", "image/png").containsEntry("uploaded by", admin().email());
        assertThat(binary.heldBy()).containsExactly("cover: " + title);
    }

    @Test
    void aHeldBinary_draggedOut_isABinaryNode_whoseHoldersExpandOntoTheCanvas() {
        String other = "Dune Messiah " + UUID.randomUUID().toString().substring(0, 8);
        AdminItemDefinitionView type = testData.itemType(bookType);
        attachCover(testData.createItem(type.id(), Map.of(propertyId(type, "title"), other)), "Reissue");
        ItemNode node = pullOutBook();

        BinaryNode binary = node.pullOutBinary("cover", 1, 60, 10);
        assertThat(binary.heldBy()).containsExactlyInAnyOrder("cover: " + title, "cover: " + other);

        binary.expand();
        assertThat(canvas.itemLabels()).as("the one already there joined, the other brought out").containsExactlyInAnyOrder(title, other);
        assertThat(canvas.lineLabels()).containsExactly("cover", "cover");
    }

    @Test
    void aBinaryNode_showsTheBinariesLinkedToIt_eachOfWhichCanGoOnTheCanvasToo() throws Exception {
        UUID thumbnail = binaryWrite.store(new BinaryProvenance.MadeBySystem("thumbnailer", "2.1", null, Map.of(), cover),
                new ByteArrayInputStream(pngBytes()));
        binaryWrite.link(cover, "imageConversions", thumbnail, Map.of());

        BinaryNode binary = pullOutBook().pullOutBinary("cover", 1, 60, 10);
        assertThat(binary.linkedCount("imageConversions")).isEqualTo(1);

        BinaryNode conversion = binary.pullOutLinked("imageConversions", 1, 520, 10);
        assertThat(conversion.facts()).containsEntry("made by", "thumbnailer 2.1");
    }

    @Test
    void expandingAnItem_bringsOutTheBinariesItHolds_joiningOneAlreadyOnTheCanvas() throws Exception {
        processor.process(new MutationRequest(List.of(), List.of(), List.of(new BinaryLinkCreateMutation(new ExistingItemReference(book),
                "scans", new IdBinaryReference(storedPng()), Map.of("page", 1))), null),
                TestPrincipals.of(admin().id(), "UI Test Admin", admin().email(), Set.of(), true));
        ItemNode node = pullOutBook();
        node.pullOutBinary("cover", 1, 60, 10);

        node.expand();
        assertThat(canvas.binaryNodes()).as("the scan brought out, the cover already there joined").hasSize(2);
        assertThat(canvas.lineLabels()).containsExactlyInAnyOrder("cover", "scans");
        assertThat(node.binaryLinkFolded("cover")).as("its binary on the canvas instead").isTrue();
    }

    private void attachCover(UUID item, String caption) {
        processor.process(new MutationRequest(List.of(), List.of(), List.of(new BinaryLinkCreateMutation(new ExistingItemReference(item),
                "cover", new IdBinaryReference(cover), Map.of("caption", caption))), null),
                TestPrincipals.of(admin().id(), "UI Test Admin", admin().email(), Set.of(), true));
    }

    /** Finds the book among a search's results, drags it onto the canvas, closes the search, and moves it to the top of the view. */
    private ItemNode pullOutBook() {
        SearchNode search = canvas.search(bookType);
        ItemNode node = search.pullOut(title, DROP_X, DROP_Y);
        search.close();
        return node.moveBy(600 - DROP_X, 10 - DROP_Y);
    }

    /** What the book holds through a binary link, as stored. */
    private List<BinaryLinkRegisterRecord> held(String binaryLink) {
        UUID perspective = testData.itemType(bookType).binaryLinks().get(binaryLink).id();
        return binaryLinks.ofItem(book).stream().filter(l -> l.perspectiveId().equals(perspective)).toList();
    }

    /** A PNG stored as the admin's upload: one no item holds, which they may attach. */
    private UUID storedPng() throws Exception {
        return binaryWrite.store(BinaryProvenance.uploadedBy(admin().id()), new ByteArrayInputStream(pngBytes()));
    }

    /** A PNG of its own: the header, then something unique, so no two have the same content. */
    private static byte[] pngBytes() {
        byte[] tail = UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[PNG.length + tail.length];
        System.arraycopy(PNG, 0, bytes, 0, PNG.length);
        System.arraycopy(tail, 0, bytes, PNG.length, tail.length);
        return bytes;
    }
}
