/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.ui.UiTestData.property;
import static org.ntrloc.ui.UiTestData.propertyId;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.ui.SearchCanvasPage.ItemNode;
import org.ntrloc.ui.SearchCanvasPage.SearchNode;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The default UI's search canvas, end to end, for each way of changing items and links there: a real admin edits what
 * they find, makes new items, links items, edits and removes links, and deletes items, each change pending until saved
 * (or discarded) together. Each test has a small catalogue of its own: books, their contributors (each link with a
 * role), jackets (each needing exactly one book), and posters (each needing an image).
 */
class SearchCanvasUiTest extends AbstractUiIntegrationTest {

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private RegisterStoreReader register;

    @Autowired
    private BinaryLinkRegisterReader binaryLinks;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private final String book = "Book-" + suffix;
    private final String person = "Person-" + suffix;
    private final String jacket = "Jacket-" + suffix;
    private final String poster = "Poster-" + suffix;

    private SearchCanvasPage canvas;

    /** Where results are dropped: clear of the search they're dragged from. */
    private static final int DROP_X = 1300;
    private static final int DROP_Y = 200;

    @BeforeEach
    void aSmallCatalogue() {
        AdminItemDefinitionView bookType = testData.createItemType(book, "title", List.of(property("title", PropertyType.STRING)), List.of());
        AdminItemDefinitionView personType = testData.createItemType(person, "name", List.of(property("name", PropertyType.STRING)), List.of());
        AdminItemDefinitionView jacketType = testData.createItemType(jacket, "title", List.of(property("title", PropertyType.STRING)), List.of());
        AdminItemDefinitionView posterType = testData.createItemType(poster, "title", List.of(property("title", PropertyType.STRING)), List.of());
        schemaService.applyMutations(List.of(
                new CreateLinkDefinitionMutation(List.of(property("role", PropertyType.STRING)), List.of(
                        new CreatePerspectiveDefinitionMutation(bookType.id(), "contributors", "UI test fixture", 0, null),
                        new CreatePerspectiveDefinitionMutation(personType.id(), "books", "UI test fixture", 0, null)), List.of()),
                new CreateLinkDefinitionMutation(List.of(), List.of(
                        new CreatePerspectiveDefinitionMutation(jacketType.id(), "book", "UI test fixture", 1, 1),
                        new CreatePerspectiveDefinitionMutation(bookType.id(), "jacket", "UI test fixture", 0, 1)), List.of()),
                new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(posterType.id(), null, "image",
                        "UI test fixture", 1, 1, "image"), List.of(), List.of())));
        openDefaultUiAs(admin());
        canvas = SearchCanvasPage.of(driver);
    }

    @Test
    void anItemsProperty_isEditedWhereItsShown_andSaved() {
        UUID ada = item(person, "name", "Ada");
        ItemNode node = pullOut(person, "Ada");

        node.edit().setField("name", "Ada Lovelace");
        assertThat(node.isChanged("name")).isTrue();
        assertThat(node.isPending()).isTrue();
        assertThat(canvas.changeCount()).isEqualTo("1 change");

        canvas.save();
        assertThat(value(person, ada, "name")).isEqualTo("Ada Lovelace");
        assertThat(canvas.item("Ada Lovelace").isPending()).isFalse();
    }

    @Test
    void aNewItem_isLinkedToAnExistingOne_andBothAreSaved() {
        UUID ada = item(person, "name", "Ada");
        ItemNode node = pullOut(person, "Ada");

        canvas.newItem(book).setField("title", "Engines").link("contributors", node);
        assertThat(canvas.changeCount()).isEqualTo("2 changes");

        canvas.save();
        UUID engines = onlyItemOf(book);
        assertThat(value(book, engines, "title")).isEqualTo("Engines");
        assertThat(linked(ada, person, "books")).containsExactly(engines);
        assertThat(canvas.item("Ada").linked("books")).containsExactly("Engines");
        assertThat(canvas.item("Engines").linked("contributors")).containsExactly("Ada");
    }

    @Test
    void aNewItem_aLinkToAnExistingOne_andAnEditToThatOne_areSavedTogether() {
        UUID ada = item(person, "name", "Ada");
        ItemNode node = pullOut(person, "Ada");

        canvas.newItem(book).setField("title", "Notes").link("contributors", node);
        node.edit().setField("name", "Ada Lovelace");
        assertThat(canvas.changeCount()).isEqualTo("3 changes");

        canvas.save();
        assertThat(value(person, ada, "name")).isEqualTo("Ada Lovelace");
        assertThat(linked(ada, person, "books")).containsExactly(onlyItemOf(book));
    }

    @Test
    void twoExistingItems_areLinked_fromEitherInEditMode() {
        UUID charles = item(person, "name", "Charles");
        UUID engine = item(book, "title", "Difference Engine");
        ItemNode engineNode = pullOut(book, "Difference Engine");
        ItemNode charlesNode = pullOut(person, "Charles", 1000, 200);

        charlesNode.edit().link("books", engineNode);
        assertThat(canvas.changeCount()).isEqualTo("1 change");

        canvas.save();
        assertThat(linked(charles, person, "books")).containsExactly(engine);
        assertThat(canvas.item("Difference Engine").linked("contributors")).containsExactly("Charles");
    }

    @Test
    void anExistingLinksProperty_isEditedInItsBox_nestedAndOnItsLine() {
        UUID ada = item(person, "name", "Ada");
        UUID notes = item(book, "title", "Notes");
        UUID link = contribute(notes, ada, "Author");
        ItemNode node = pullOut(person, "Ada");
        assertThat(node.linkTo("Notes").value("role")).isEqualTo("Author");

        node.edit().linkTo("Notes").setField("role", "Editor");
        canvas.save();
        assertThat(role(link)).isEqualTo("Editor");
        assertThat(canvas.item("Ada").doneEditing().linkTo("Notes").value("role")).isEqualTo("Editor");

        canvas.item("Ada").expand();
        assertThat(canvas.lineBoxes()).singleElement().satisfies(box -> assertThat(box.value("role")).isEqualTo("Editor"));
        canvas.item("Ada").edit();
        canvas.lineBoxes().getFirst().setField("role", "Translator");
        canvas.save();
        assertThat(role(link)).isEqualTo("Translator");
        canvas.item("Ada").doneEditing();
        assertThat(canvas.lineBoxes().getFirst().value("role")).isEqualTo("Translator");
    }

    @Test
    void aLinkIsRemoved_butNotOneItsItemNeeds() {
        UUID ada = item(person, "name", "Ada");
        UUID notes = item(book, "title", "Notes");
        contribute(notes, ada, "Author");
        UUID cover = item(jacket, "title", "Notes jacket");
        jacketFor(cover, notes);

        ItemNode node = pullOut(person, "Ada");
        node.edit().linkTo("Notes").remove();
        assertThat(node.linkTo("Notes").isRemoved()).isTrue();
        canvas.save();
        assertThat(linked(ada, person, "books")).isEmpty();

        ItemNode jacketNode = pullOut(jacket, "Notes jacket", 1000, 200);
        jacketNode.edit().linkTo("Notes").remove();
        assertThat(jacketNode.reasons()).containsExactly("a " + jacket + " needs exactly 1 through 'book'");
        assertThat(canvas.canSave(false)).isFalse();
        canvas.discard();
        assertThat(linked(cover, jacket, "book")).containsExactly(notes);
    }

    @Test
    void anItemIsDeleted_andWhatThatLeavesShort_isBroughtOutToBeDealtWith() {
        UUID notes = item(book, "title", "Notes");
        UUID cover = item(jacket, "title", "Notes jacket");
        jacketFor(cover, notes);
        ItemNode node = pullOut(book, "Notes");

        node.delete();
        ItemNode brought = canvas.item("Notes jacket");
        assertThat(brought.reasons()).containsExactly("a " + jacket + " needs exactly 1 through 'book'");
        assertThat(brought.ways()).containsExactly("Link book", "Delete this " + jacket);
        assertThat(canvas.canSave(false)).isFalse();

        canvas.item("Notes").keep();
        new org.openqa.selenium.support.ui.WebDriverWait(driver, java.time.Duration.ofSeconds(15))
                .until(d -> canvas.itemLabels().equals(List.of("Notes")));
        assertThat(canvas.hasPendingChange()).isFalse();

        canvas.item("Notes").delete();
        canvas.item("Notes jacket").chooseWay("Delete this " + jacket);
        assertThat(canvas.changeCount()).isEqualTo("2 changes");
        canvas.save();
        assertThat(register.countItemsOfType(testData.itemType(book).id())).isZero();
        assertThat(register.countItemsOfType(testData.itemType(jacket).id())).isZero();
        assertThat(canvas.itemLabels()).isEmpty();
    }

    @Test
    void aNewItemsRequiredImage_isChosen_andUploadedWhenTheChangeIsSaved(@TempDir Path dir) throws Exception {
        var draft = canvas.newItem(poster).setField("title", "Harbour");
        assertThat(canvas.summaryReasons()).contains("'image' needs at least 1 binary");
        assertThat(canvas.canSave(false)).isFalse();

        draft.chooseFile("image", Files.write(dir.resolve("harbour.png"), pngBytes()));
        assertThat(canvas.canSave(true)).isTrue();
        canvas.save();

        UUID harbour = onlyItemOf(poster);
        assertThat(value(poster, harbour, "title")).isEqualTo("Harbour");
        assertThat(binaryLinks.ofItem(harbour)).hasSize(1);
    }

    @Test
    void discard_throwsAwayEverythingPending() {
        UUID ada = item(person, "name", "Ada");
        ItemNode node = pullOut(person, "Ada");
        node.edit().setField("name", "Someone else");
        canvas.newItem(book).setField("title", "Never saved");
        node.delete();

        canvas.discard();
        ItemNode after = canvas.item("Ada");
        assertThat(after.isDeleted()).isFalse();
        assertThat(after.isPending()).isFalse();
        assertThat(after.shown("name")).isEqualTo("Ada");
        assertThat(driver.findElements(org.openqa.selenium.By.cssSelector("draft-node"))).isEmpty();
        assertThat(value(person, ada, "name")).isEqualTo("Ada");
        assertThat(register.countItemsOfType(testData.itemType(book).id())).isZero();
    }

    /**
     * Finds the item with this label among a search's results and drags it onto the canvas beside the search, closes
     * the search, and moves the item to (x, y) from the canvas's top-left.
     */
    private ItemNode pullOut(String itemType, String label) {
        // Right of where new items' drafts open, with room on its right for what's broken out beside it.
        return pullOut(itemType, label, 600, 200);
    }

    private ItemNode pullOut(String itemType, String label, int x, int y) {
        SearchNode search = canvas.search(itemType);
        ItemNode node = search.pullOut(label, DROP_X, DROP_Y);
        search.close();
        return node.moveBy(x - DROP_X, y - DROP_Y);
    }

    private UUID item(String itemType, String property, String value) {
        AdminItemDefinitionView type = testData.itemType(itemType);
        return testData.createItem(type.id(), Map.of(propertyId(type, property), value));
    }

    /** Links a person to a book as a contributor in this role; the link's id. */
    private UUID contribute(UUID book, UUID person, String role) {
        AdminItemLinkPerspectiveView contributors = perspective(this.book, "contributors");
        UUID roleId = schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(contributors.linkId())).findFirst()
                .orElseThrow().properties().getFirst().id();
        testData.createLink(contributors.linkId(), contributors.id(), book, perspective(this.person, "books").id(), person, Map.of(roleId, role));
        return register.findLinksForItem(person).getFirst().linkId();
    }

    private void jacketFor(UUID cover, UUID book) {
        AdminItemLinkPerspectiveView bookOfJacket = perspective(jacket, "book");
        testData.createLink(bookOfJacket.linkId(), bookOfJacket.id(), cover, perspective(this.book, "jacket").id(), book);
    }

    private AdminItemLinkPerspectiveView perspective(String itemType, String name) {
        return testData.itemType(itemType).links().get(name).getFirst();
    }

    private Object value(String itemType, UUID itemId, String property) {
        AdminItemDefinitionView type = testData.itemType(itemType);
        return register.currentPropertiesById(itemId, type.id()).get(propertyId(type, property));
    }

    private Object role(UUID linkId) {
        AdminItemLinkPerspectiveView contributors = perspective(book, "contributors");
        Map<UUID, Object> values = register.currentLinkPropertiesById(linkId, contributors.linkId());
        return values.values().stream().findFirst().orElse(null);
    }

    private List<UUID> linked(UUID itemId, String itemType, String link) {
        return register.linkedItemIds(List.of(itemId), perspective(itemType, link).id()).getOrDefault(itemId, List.of());
    }

    private UUID onlyItemOf(String itemType) {
        return register.itemIdsOfType(testData.itemType(itemType).id(), 2).stream().reduce((a, b) -> {
            throw new AssertionError("more than one " + itemType);
        }).orElseThrow();
    }

    /** A PNG of its own: the header, then something unique. */
    private static byte[] pngBytes() {
        byte[] header = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n',
                0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0};
        byte[] tail = UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[header.length + tail.length];
        System.arraycopy(header, 0, bytes, 0, header.length);
        System.arraycopy(tail, 0, bytes, header.length, tail.length);
        return bytes;
    }
}
