/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.ui.UiTestData.property;
import static org.ntrloc.ui.UiTestData.propertyId;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateMachineView;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.ntrloc.ui.SearchCanvasPage.ItemNode;
import org.ntrloc.ui.SearchCanvasPage.SearchNode;
import org.ntrloc.ui.UiTestData.Transition;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * What an item node says of an item beyond its values, on the default UI's search canvas: the state it's in per state
 * machine and its categories, each shown or not as the Display menu picks (an admin may have its categories decided
 * again); and, whatever the display, that it's behind its type, with what it lacks, where an edit can aim at the newer
 * revision and so move it up. Each test has a ticket type of its own, with a "Workflow" state machine (Open, Closed).
 */
class SearchCanvasDetailsUiTest extends AbstractUiIntegrationTest {

    private static final int DROP_X = 1300;
    private static final int DROP_Y = 200;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private AccessService accessService;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignment;

    @Autowired
    private InternalPrincipalResolver principals;

    @Autowired
    private ConformanceRegister conformance;

    @Autowired
    private RegisterStoreReader register;

    private final String ticketType = "Ticket-" + UUID.randomUUID().toString().substring(0, 8);
    private AdminStateMachineView workflow;
    private SearchCanvasPage canvas;

    @BeforeEach
    void aTicketTypeWithAWorkflow() {
        testData.createItemType(ticketType, "name", List.of(property("name", PropertyType.STRING)), List.of());
        workflow = testData.createStateMachine(ticketType, "Workflow", List.of("Open", "Closed"), List.of(
                new Transition("__start__", "Open", "Open"), new Transition("Open", "Closed", "Close")));
        openDefaultUiAs(admin());
        canvas = SearchCanvasPage.of(driver);
    }

    @Test
    void theStateAnItemIsIn_isShownPerStateMachine_aDashForOneItHasntEntered() {
        ticket("Leaky tap", true);
        ticket("New request", false);

        assertThat(pullOut("Leaky tap", 600).states()).containsExactly(Map.entry("Workflow", "Open"));
        assertThat(pullOut("New request", 1000).states()).containsExactly(Map.entry("Workflow", "—"));
    }

    @Test
    void anItemsCategories_areShown_andAnAdminMayHaveThemDecidedAgain() {
        UUID tap = ticket("Leaky tap", true);
        String category = "Plumbing-" + UUID.randomUUID().toString().substring(0, 8);
        UUID categoryId = accessService.createCategory(category, "", "ITEM_TYPE", testData.itemType(ticketType).id()).id();
        categoryAssignment.addItemCategory(tap, categoryId, principals.byId(admin().id()).orElseThrow(), "UI test");

        ItemNode node = pullOut("Leaky tap", 600);
        assertThat(node.categories()).contains(category);
        assertThat(node.recalculateCategories()).startsWith("Recalculated: ");
    }

    @Test
    void statesAndCategories_areShownOrNotAsTheDisplayPicks() {
        ticket("Leaky tap", true);
        ItemNode node = pullOut("Leaky tap", 600);
        assertThat(node.states()).isNotEmpty();
        assertThat(node.categories()).isNotNull();

        node.toggleDisplay("states").toggleDisplay("categories");

        assertThat(node.states()).isEmpty();
        assertThat(node.categories()).isNull();
    }

    @Test
    void aSearchsResults_showTheirStatesAndCategories_asItsDisplayPicks() {
        UUID tap = ticket("Leaky tap", true);
        String category = "Plumbing-" + UUID.randomUUID().toString().substring(0, 8);
        UUID categoryId = accessService.createCategory(category, "", "ITEM_TYPE", testData.itemType(ticketType).id()).id();
        categoryAssignment.addItemCategory(tap, categoryId, principals.byId(admin().id()).orElseThrow(), "UI test");

        SearchNode search = canvas.search(ticketType);
        assertThat(search.resultStates("Leaky tap")).containsExactly("Workflow: Open");
        assertThat(search.resultCategories("Leaky tap")).contains(category);

        search.toggleDisplay("states").toggleDisplay("categories");
        assertThat(search.resultStates("Leaky tap")).isEmpty();
        assertThat(search.resultCategories("Leaky tap")).isNull();
    }

    @Test
    void anItemBehindItsType_saysSo_withWhatItLacks() {
        ticket("Leaky tap", true);
        requireSerial();

        assertThat(pullOut("Leaky tap", 600).lagging())
                .containsExactly("At revision 1 of its type; the latest is 2.", "'serial' is required");
    }

    @Test
    void anEditAimedAtTheLatestRevision_fillsWhatItLacks_andMovesTheItemUp() {
        UUID tap = ticket("Leaky tap", true);
        requireSerial();
        ItemNode node = pullOut("Leaky tap", 600).edit();
        assertThat(node.revisionChoices()).containsExactly("as it is (revision 1)", "towards revision 2 (latest)");
        assertThat(node.hasField("serial")).as("revision 1 has no serial").isFalse();

        node.editTowards("towards revision 2 (latest)").setField("serial", "SN-1");
        canvas.save();

        assertThat(conformance.current(tap).orElseThrow().revision()).isEqualTo(2);
        AdminItemDefinitionView type = testData.itemType(ticketType);
        assertThat(register.currentPropertiesById(tap, type.id()).get(propertyId(type, "serial"))).isEqualTo("SN-1");
        assertThat(node.lagging()).isEmpty();
    }

    /** A ticket with this name, in the Workflow's Open state or in none. */
    private UUID ticket(String name, boolean open) {
        AdminItemDefinitionView type = testData.itemType(ticketType);
        return testData.createItem(type.id(), Map.of(propertyId(type, "name"), name),
                open ? Map.of(workflow.id(), UiTestData.stateIds(workflow).get("Open")) : Map.of());
    }

    /** The type moves on: a newer revision requires a serial, which tickets made before don't have. */
    private void requireSerial() {
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, testData.itemType(ticketType).id(),
                "serial", "UI test fixture", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.REQUIRED, false, null)));
    }

    /** Finds the ticket among a search's results, drags it onto the canvas, closes the search, and moves it to (x, 10). */
    private ItemNode pullOut(String name, int x) {
        SearchNode search = canvas.search(ticketType);
        ItemNode node = search.pullOut(name, DROP_X, DROP_Y);
        search.close();
        return node.moveBy(x - DROP_X, 10 - DROP_Y);
    }
}
