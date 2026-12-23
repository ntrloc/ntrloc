/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.ui.UiTestData.property;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.changeset.ChangesetApplyService;
import org.ntrloc.graph.configuration.access.role.ChangesetRoleService;
import org.ntrloc.graph.configuration.changeset.ChangesetService;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.ntrloc.graph.configuration.sandbox.SandboxService;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The user menu, as an admin: who's signed in, impersonating a user who isn't an admin (Search then
 * offers what that user sees, in live or in a sandbox), switching to another, stopping, and logging out.
 */
class UserMenuUiTest extends AbstractUiIntegrationTest {

    private static final String GADGET_TYPE = "UiMenuGadget";

    @Autowired
    private UserStore userStore;

    @Autowired
    private ChangesetService changesetService;

    @Autowired
    private ChangesetRoleService changesetRoleService;

    @Autowired
    private ChangesetApplyService changesetApplyService;

    @Autowired
    private SandboxService sandboxService;

    @Autowired
    private InternalPrincipalResolver principals;

    private static UUID gadgetTypeId;

    private final String tag = UUID.randomUUID().toString().substring(0, 8);

    private UserStore.UserRecord pat;
    private UserStore.UserRecord sam;

    @BeforeEach
    void createUsersAndAType() {
        if (gadgetTypeId == null) {
            gadgetTypeId = testData.createItemType(GADGET_TYPE, "name", List.of(property("name", PropertyType.STRING)), List.of()).id();
        }
        pat = userStore.createUser("Pat " + tag, "pat-" + tag + "@example.com", false);
        sam = userStore.createUser("Sam " + tag, "sam-" + tag + "@example.com", false);
        userStore.createUser("Other admin " + tag, "admin-" + tag + "@example.com", true);
    }

    private List<String> searchableTypes() {
        return SearchPanePage.openNew(driver).itemTypes();
    }

    @Test
    void anAdmin_seesTheirName_andCanImpersonateAnyoneWhoIsntAnAdmin() {
        openAdminUiAs(admin(), "/search");
        UserMenuPage menu = UserMenuPage.of(driver);

        assertThat(menu.shown()).isEqualTo("UI Test Admin");
        assertThat(menu.impersonating()).isFalse();
        assertThat(menu.action()).isEqualTo("Logout");
        assertThat(menu.impersonatable())
                .contains("Pat " + tag + " (" + pat.email() + ")", "Sam " + tag + " (" + sam.email() + ")")
                .noneMatch(u -> u.startsWith("Other admin") || u.startsWith("UI Test Admin"));
    }

    @Test
    void impersonating_showsWhoIsImpersonated_andSearchOffersOnlyWhatTheySee_untilItStops() {
        openAdminUiAs(admin(), "/search");
        UserMenuPage menu = UserMenuPage.of(driver);
        assertThat(searchableTypes()).contains(GADGET_TYPE);

        menu.impersonate("Pat " + tag);

        assertThat(menu.shown()).isEqualTo("Pat " + tag + " " + pat.email() + " IMPERSONATED");
        assertThat(menu.impersonating()).isTrue();
        assertThat(menu.action()).isEqualTo("Stop impersonation");
        // Pat holds no role, so sees no item type at all.
        assertThat(searchableTypes()).doesNotContain(GADGET_TYPE);

        menu.impersonate("Sam " + tag);
        assertThat(menu.shown()).isEqualTo("Sam " + tag + " " + sam.email() + " IMPERSONATED");

        menu.stopImpersonating("UI Test Admin");
        assertThat(menu.impersonating()).isFalse();
        assertThat(searchableTypes()).contains(GADGET_TYPE);
    }

    @AfterEach
    void closeSandboxesAndDiscardChangesets() {
        var admin = principals.byId(admin().id()).orElseThrow();
        sandboxService.openSandboxes(admin).forEach(sb -> sandboxService.close(sb.id(), admin));
        discardOpenChangesets(changesetService, changesetApplyService, admin);
    }

    // In a sandbox, impersonating shows what its changeset gives the user (docs/ntrloc-changesets-plan.md step 5.4):
    // here a creator role on the type, made in the changeset only.
    @Test
    void impersonatingInASandbox_searchOffersWhatItsChangesetGivesThem() {
        var admin = principals.byId(admin().id()).orElseThrow();
        var changeset = changesetService.start("Pat creates " + tag, admin);
        changesetRoleService.create(scopeOf(changesetService, changeset, admin),
                new Role(null, gadgetTypeId, "Gadget creators " + tag, null, Role.Kind.CREATOR, false, java.util.Set.of(), List.of(), List.of(),
                        java.util.Set.of(), java.util.Set.of()),
                List.of(new Role.Assignment(null, "USER", pat.id())));
        sandboxService.start("Trying Pat " + tag, changeset.id(), admin);
        openAdminUiAs(admin(), "/search");
        UserMenuPage menu = UserMenuPage.of(driver);
        menu.impersonate("Pat " + tag);
        assertThat(searchableTypes()).doesNotContain(GADGET_TYPE);

        SearchPanePage pane = SearchPanePage.openNew(driver);

        // The schema is read again on entering and leaving the sandbox.
        WorkspaceSwitchPage.of(driver).chooseSandbox("Trying Pat " + tag);
        await().until(d -> pane.itemTypes().contains(GADGET_TYPE));
        WorkspaceSwitchPage.of(driver).chooseSandbox("No sandbox");
        await().until(d -> !pane.itemTypes().contains(GADGET_TYPE));
        menu.stopImpersonating("UI Test Admin");
    }

    @Test
    void loggingOut_endsTheSession() {
        openAdminUiAs(admin(), "/search");

        UserMenuPage.of(driver).logout();
        await().until(ExpectedConditions.urlToBe(serverUrl("/login")));
        forgetSignIn();

        driver.get(serverUrl(ADMIN_UI_PATH + "/search"));
        await().until(ExpectedConditions.visibilityOfElementLocated(By.name("username")));
    }
}
