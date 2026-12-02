package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.ui.UiTestData.property;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The user menu, as an admin: who's signed in, impersonating a user who isn't an admin (Search then
 * offers what that user sees), switching to another, stopping, and logging out.
 */
class UserMenuUiTest extends AbstractUiIntegrationTest {

    private static final String GADGET_TYPE = "UiMenuGadget";

    @Autowired
    private UserStore userStore;

    private static boolean gadgetTypeCreated;

    private final String tag = UUID.randomUUID().toString().substring(0, 8);

    private UserStore.UserRow pat;
    private UserStore.UserRow sam;

    @BeforeEach
    void createUsersAndAType() {
        if (!gadgetTypeCreated) {
            testData.createItemType(GADGET_TYPE, "name", List.of(property("name", PropertyType.STRING)), List.of());
            gadgetTypeCreated = true;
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

    @Test
    void loggingOut_endsTheSession() {
        openAdminUiAs(admin(), "/search");

        UserMenuPage.of(driver).logout();
        forgetSignIn();

        driver.get(serverUrl(ADMIN_UI_PATH + "/search"));
        await().until(ExpectedConditions.visibilityOfElementLocated(By.name("username")));
    }
}
