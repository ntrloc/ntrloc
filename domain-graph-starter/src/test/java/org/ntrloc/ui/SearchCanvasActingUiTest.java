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
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.access.role.ChangesetRoleService;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.configuration.changeset.ChangesetApplyService;
import org.ntrloc.graph.configuration.changeset.ChangesetService;
import org.ntrloc.graph.configuration.sandbox.SandboxService;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.ui.SearchCanvasPage.ItemNode;
import org.ntrloc.ui.SearchCanvasPage.SearchNode;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * An admin acting as someone else on the default UI, from the user menu: anyone who isn't an admin; everything then shown
 * (live, or a sandbox they're invited to) is what that user sees, until the admin stops, and acting as them lasts the
 * tab, across a reload; a pending change keeps the tab acting as whoever it was made as. Each test has a gadget type
 * (only admins see it) and users Pat and Sam, who hold no role, of its own.
 */
class SearchCanvasActingUiTest extends AbstractUiIntegrationTest {

    @Autowired
    private UserStore userStore;

    @Autowired
    private SandboxService sandboxService;

    @Autowired
    private ChangesetService changesetService;

    @Autowired
    private ChangesetRoleService changesetRoleService;

    @Autowired
    private ChangesetApplyService changesetApplyService;

    @Autowired
    private InternalPrincipalResolver principals;

    private final String tag = UUID.randomUUID().toString().substring(0, 8);
    private final String gadgetType = "Gadget-" + tag;
    private UserStore.UserRecord pat;
    private UserStore.UserRecord sam;
    private SearchCanvasPage canvas;

    @BeforeEach
    void aGadgetTypeAndTwoUsers() {
        AdminItemDefinitionView type = testData.createItemType(gadgetType, "name", List.of(property("name", PropertyType.STRING)), List.of());
        testData.createItem(type.id(), Map.of(propertyId(type, "name"), "Widget"));
        pat = userStore.createUser("Pat " + tag, "pat-" + tag + "@example.com", false);
        sam = userStore.createUser("Sam " + tag, "sam-" + tag + "@example.com", false);
        userStore.createUser("Other admin " + tag, "admin-" + tag + "@example.com", true);
    }

    @AfterEach
    void stopActingAndClose() {
        // Acting for someone lasts the tab: the next test starts as the admin.
        if (canvas != null && canvas.userMenuSummary().startsWith("Acting as")) canvas.stopActing();
        sandboxService.openSandboxes(adminPrincipal()).forEach(sb -> sandboxService.close(sb.id(), adminPrincipal()));
        discardOpenChangesets(changesetService, changesetApplyService, adminPrincipal());
    }

    @Test
    void anAdmin_mayActAsAnyoneWhoIsntAnAdmin() {
        open();
        assertThat(canvas.userMenuSummary()).isEqualTo("UI Test Admin");
        List<String> listed = List.of("Pat " + tag + " " + pat.email(), "Sam " + tag + " " + sam.email());
        await().until(d -> canvas.actableUsers().containsAll(listed)); // the list loads after the menu opens
        assertThat(canvas.actableUsers()).noneMatch(u -> u.startsWith("Other admin") || u.startsWith("UI Test Admin"));
    }

    @Test
    void actingAsSomeone_showsWhatTheySee_untilTheAdminStops_evenAcrossAReload() {
        open();
        assertThat(canvas.searchableTypes()).contains(gadgetType);

        canvas.actAs("Pat " + tag);
        // Pat holds no role, so sees no item type at all.
        assertThat(canvas.searchableTypes()).doesNotContain(gadgetType);

        driver.navigate().refresh();
        canvas = SearchCanvasPage.of(driver);
        assertThat(canvas.userMenuSummary()).isEqualTo("Acting as Pat " + tag);

        canvas.actAs("Sam " + tag);
        assertThat(canvas.userMenuSummary()).isEqualTo("Acting as Sam " + tag);

        canvas.stopActing();
        assertThat(canvas.searchableTypes()).contains(gadgetType);
    }

    // In a sandbox they're invited to, acting as someone shows what its changeset gives them: here a creator role on the
    // type, made in the changeset only.
    @Test
    void actingAsSomeoneInASandbox_showsWhatItsChangesetGivesThem() {
        var changeset = changesetService.start("Pat creates " + tag, adminPrincipal());
        changesetRoleService.create(scopeOf(changesetService, changeset, adminPrincipal()),
                new Role(null, testData.itemType(gadgetType).id(), "Gadget creators " + tag, null, Role.Kind.CREATOR, false, Set.of(),
                        List.of(), List.of(), Set.of(), Set.of()),
                List.of(new Role.Assignment(null, "USER", pat.id())));
        var sandbox = sandboxService.start("Trying Pat " + tag, changeset.id(), adminPrincipal());
        sandboxService.invite(sandbox.id(), pat.id(), adminPrincipal());
        open();

        canvas.actAs("Pat " + tag);
        assertThat(canvas.searchableTypes()).doesNotContain(gadgetType);
        canvas.chooseWorkspace("Sandbox: Trying Pat " + tag);
        assertThat(canvas.searchableTypes()).contains(gadgetType);
        canvas.chooseWorkspace("Live");
        assertThat(canvas.searchableTypes()).doesNotContain(gadgetType);
    }

    @Test
    void aPendingChange_keepsTheTabActingAsWhoeverItWasMadeAs() {
        open();
        SearchNode search = canvas.search(gadgetType);
        ItemNode node = search.pullOut("Widget", 1300, 200);
        search.close();
        assertThat(canvas.actingChangeable()).isTrue();

        node.moveBy(-700, 0).edit().setField("name", "Widget, large");
        assertThat(canvas.actingChangeable()).isFalse();

        canvas.discard();
        assertThat(canvas.actingChangeable()).isTrue();
    }

    private void open() {
        openDefaultUiAs(admin());
        canvas = SearchCanvasPage.of(driver);
    }

    private NtrlocPrincipal adminPrincipal() {
        return principals.byId(admin().id()).orElseThrow();
    }
}
