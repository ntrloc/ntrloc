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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.sandbox.SandboxService;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.ui.SearchCanvasPage.ItemNode;
import org.ntrloc.ui.SearchCanvasPage.SearchNode;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Where the default UI's canvas works: live, or a sandbox the user can work in, chosen in the header. In a sandbox it
 * reads through it, and offers no way to change items, which can't be changed there yet; switching keeps the canvas,
 * reading it again from where it now works; and a pending change keeps the tab where the change was made. Each test has
 * a widget type and a sandbox of its own.
 */
class SearchCanvasWorkspaceUiTest extends AbstractUiIntegrationTest {

    private static final int DROP_X = 1300;
    private static final int DROP_Y = 200;

    @Autowired
    private SandboxService sandboxService;

    @Autowired
    private InternalPrincipalResolver principals;

    private final String tag = UUID.randomUUID().toString().substring(0, 8);
    private final String widgetType = "Widget-" + tag;
    private final String sandbox = "Trying " + tag;
    private SearchCanvasPage canvas;

    @BeforeEach
    void aWidgetAndASandbox() {
        AdminItemDefinitionView type = testData.createItemType(widgetType, "name", List.of(property("name", PropertyType.STRING)), List.of());
        testData.createItem(type.id(), Map.of(propertyId(type, "name"), "Sprocket"));
        sandboxService.start(sandbox, null, adminPrincipal());
        openDefaultUiAs(admin());
        canvas = SearchCanvasPage.of(driver);
    }

    @AfterEach
    void closeSandboxes() {
        sandboxService.openSandboxes(adminPrincipal()).forEach(sb -> sandboxService.close(sb.id(), adminPrincipal()));
    }

    @Test
    void inASandbox_aSearchReadsThroughIt_andNothingOffersToChangeItems() {
        canvas.chooseWorkspace("Sandbox: " + sandbox);
        assertThat(canvas.sandboxBand()).isEqualTo("In sandbox '" + sandbox + "' — items are read here; they can't be changed in a sandbox yet.");
        assertThat(canvas.offersNewItem()).isFalse();

        SearchNode search = canvas.search(widgetType);
        assertThat(search.resultTitles()).containsExactly("Sprocket");
        ItemNode node = search.pullOut("Sprocket", DROP_X, DROP_Y);
        assertThat(node.offersEdit()).isFalse();
        assertThat(node.offersDelete()).isFalse();
    }

    @Test
    void switchingWorkspace_keepsTheCanvas_andReadsItAgainFromWhereItNowWorks() {
        SearchNode search = canvas.search(widgetType);
        ItemNode node = search.pullOut("Sprocket", DROP_X, DROP_Y);
        assertThat(node.offersEdit()).isTrue();

        canvas.chooseWorkspace("Sandbox: " + sandbox);
        assertThat(canvas.item("Sprocket").offersEdit()).isFalse();
        assertThat(search.resultTitles()).as("run again there").containsExactly("Sprocket");

        canvas.chooseWorkspace("Live");
        assertThat(canvas.sandboxBand()).isNull();
        assertThat(canvas.offersNewItem()).isTrue();
        assertThat(canvas.item("Sprocket").offersEdit()).isTrue();
    }

    @Test
    void aPendingChange_keepsTheTabWhereItWasMade_untilSavedOrDiscarded() {
        SearchNode search = canvas.search(widgetType);
        ItemNode node = search.pullOut("Sprocket", DROP_X, DROP_Y);
        search.close();
        assertThat(canvas.workspaceChangeable()).isTrue();

        node.moveBy(600 - DROP_X, 0).edit().setField("name", "Sprocket, large");
        assertThat(canvas.workspaceChangeable()).isFalse();

        canvas.discard();
        assertThat(canvas.workspaceChangeable()).isTrue();
    }

    private NtrlocPrincipal adminPrincipal() {
        return principals.byId(admin().id()).orElseThrow();
    }
}
