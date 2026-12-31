/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;

/**
 * The admin UI's header: which system and environment this is, and the user menu (who's signed in, and logging out).
 * Acting as a user is the default UI's (SearchCanvasActingUiTest).
 */
class UserMenuUiTest extends AbstractUiIntegrationTest {

    @Test
    void theHeader_namesTheSystemAndItsEnvironment() {
        openAdminUiAs(admin(), "/schema");

        await().until(ExpectedConditions.textToBe(By.cssSelector(".navbar-brand"), "domain-graph"));
        assertThat(driver.findElement(By.cssSelector(".navbar-environment")).getText()).isEqualTo("test");
    }

    @Test
    void anAdmin_seesTheirName_andMayLogOut() {
        openAdminUiAs(admin(), "/schema");
        UserMenuPage menu = UserMenuPage.of(driver);

        assertThat(menu.shown()).isEqualTo("UI Test Admin");
        assertThat(menu.action()).isEqualTo("Logout");
    }

    @Test
    void loggingOut_endsTheSession() {
        openAdminUiAs(admin(), "/schema");

        UserMenuPage.of(driver).logout();
        await().until(ExpectedConditions.urlToBe(serverUrl("/login")));
        forgetSignIn();

        driver.get(serverUrl(ADMIN_UI_PATH + "/schema"));
        await().until(ExpectedConditions.visibilityOfElementLocated(By.name("username")));
    }
}
