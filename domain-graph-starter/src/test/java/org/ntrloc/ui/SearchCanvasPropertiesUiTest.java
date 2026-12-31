/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.ui.UiTestData.group;
import static org.ntrloc.ui.UiTestData.property;
import static org.ntrloc.ui.UiTestData.propertyId;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateControlledListMutation;
import org.ntrloc.graph.configuration.schema.mutation.NewControlledListReference;
import org.ntrloc.graph.configuration.schema.mutation.SetPropertyControlledListMutation;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.ui.SearchCanvasPage.ItemNode;
import org.ntrloc.ui.SearchCanvasPage.SearchNode;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Properties beyond single top-level values, on the default UI's search canvas: those in a group (shown under its
 * name, edited where they're shown, searched and sorted by "group › property") and those holding several values (typed
 * in one by one, or picked from their list). Each test has a book type of its own: a title, a "dimensions" group
 * (height, width), "keywords" (a list) and "audiences" (a set, from a list of values).
 */
class SearchCanvasPropertiesUiTest extends AbstractUiIntegrationTest {

    private static final int DROP_X = 1300;
    private static final int DROP_Y = 200;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private RegisterStoreReader register;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private final String book = "Book-" + suffix;

    private SearchCanvasPage canvas;

    @BeforeEach
    void aBookType() {
        AdminItemDefinitionView type = testData.createItemType(book, "title", List.of(
                property("title", PropertyType.STRING),
                property("keywords", PropertyType.STRING, PropertyCardinality.LIST, PropertyUsage.OPTIONAL),
                property("audiences", PropertyType.STRING, PropertyCardinality.SET, PropertyUsage.OPTIONAL)), List.of(
                group("dimensions", property("height", PropertyType.DECIMAL), property("width", PropertyType.DECIMAL))));
        String list = "audiences-" + suffix;
        schemaService.applyMutations(List.of(
                new CreateControlledListMutation(list, list, PropertyType.STRING, List.of(
                        new CreateControlledListMutation.Entry("Children", "Children"),
                        new CreateControlledListMutation.Entry("Teens", "Teens"),
                        new CreateControlledListMutation.Entry("Adults", "Adults"))),
                new SetPropertyControlledListMutation(propertyId(type, "audiences"), new NewControlledListReference(list))));
        openDefaultUiAs(admin());
        canvas = SearchCanvasPage.of(driver);
    }

    @Test
    void aNewItemsGroupedAndMultiValuedProperties_areFilledIn_andSaved() {
        canvas.newItem(book).setField("title", "Tide Tables").setField("dimensions.height", "23.5")
                .addValue("keywords", "sea").addValue("keywords", "almanac")
                .toggleValue("audiences", "Teens").toggleValue("audiences", "Adults");
        canvas.save();

        UUID saved = register.itemIdsOfType(testData.itemType(book).id(), 2).getFirst();
        assertThat(number(saved, "dimensions.height")).isEqualTo(23.5);
        assertThat(value(saved, "keywords")).isEqualTo(List.of("sea", "almanac"));
        assertThat((Collection<Object>) value(saved, "audiences")).containsExactlyInAnyOrder("Teens", "Adults");
        ItemNode node = canvas.item("Tide Tables");
        assertThat(node.shown("dimensions.height")).isEqualTo("23.5");
        assertThat(node.shown("keywords")).isEqualTo("sea, almanac");
    }

    @Test
    void groupedAndMultiValuedProperties_areEditedWhereTheyreShown() {
        UUID tides = tideTables("Tide Tables", 23.5);
        ItemNode node = pullOut("Tide Tables");
        assertThat(node.shown("dimensions.width")).isEqualTo("15");
        assertThat(node.shown("audiences")).isEqualTo("Teens, Adults");

        node.edit().setField("dimensions.height", "24").removeValue("keywords", 1).toggleValue("audiences", "Teens");
        assertThat(node.isChanged("dimensions.height")).isTrue();
        assertThat(node.isChanged("keywords")).isTrue();
        canvas.save();

        assertThat(number(tides, "dimensions.height")).isEqualTo(24.0);
        assertThat(number(tides, "dimensions.width")).as("left as it was").isEqualTo(15.0);
        assertThat(value(tides, "keywords")).isEqualTo(List.of("almanac"));
        assertThat((Collection<Object>) value(tides, "audiences")).containsExactly("Adults");
    }

    @Test
    void aGroupsBoxInTheDisplayMenu_showsOrHidesEverythingInIt() {
        tideTables("Tide Tables", 23.5);
        ItemNode node = pullOut("Tide Tables");
        assertThat(node.showsGroup("dimensions")).isTrue();

        node.toggleDisplay("dimensions");
        assertThat(node.showsGroup("dimensions")).isFalse();

        node.toggleDisplay("height");
        assertThat(node.shown("dimensions.height")).isEqualTo("23.5");
    }

    @Test
    void aSearch_findsAndSortsByAPropertyInAGroup() {
        tideTables("Tall", 30);
        tideTables("Short", 18);

        SearchNode search = canvas.search(book);
        assertThat(search.sortChoices()).contains("sort by dimensions › height", "sort by dimensions › width");
        assertThat(search.where("dimensions › height", "30").go().resultTitles()).containsExactly("Tall");
    }

    /** A book with this title and height, 15 wide, keywords "sea" and "almanac", for teens and adults. */
    private UUID tideTables(String title, double height) {
        AdminItemDefinitionView type = testData.itemType(book);
        return testData.createItem(type.id(), Map.of(
                propertyId(type, "title"), title,
                propertyId(type, "dimensions.height"), height,
                propertyId(type, "dimensions.width"), 15.0,
                propertyId(type, "keywords"), List.of("sea", "almanac"),
                propertyId(type, "audiences"), List.of("Teens", "Adults")));
    }

    /**
     * Finds the book among a search's results, drags it onto the canvas, closes the search, and moves it to the top of
     * the view, where all of it fits in edit mode.
     */
    private ItemNode pullOut(String title) {
        SearchNode search = canvas.search(book);
        ItemNode node = search.pullOut(title, DROP_X, DROP_Y);
        search.close();
        return node.moveBy(600 - DROP_X, 10 - DROP_Y);
    }

    /** A number as stored, whichever kind of number it came as. */
    private double number(UUID itemId, String path) {
        return ((Number) value(itemId, path)).doubleValue();
    }

    private Object value(UUID itemId, String path) {
        AdminItemDefinitionView type = testData.itemType(book);
        return register.currentPropertiesById(itemId, type.id()).get(propertyId(type, path));
    }
}
