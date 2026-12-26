/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.extension.ExtendWith;
import org.ntrloc.graph.TestDatabases;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.signin.AbstractLdapIntegrationTest;
import org.openqa.selenium.By;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Signing in to the React admin UI through the real login page with LDAP credentials. Admin comes from the ntrloc
 * account, never the directory. The schema view's item types come from an admin-only API, so seeing a seeded one proves
 * the admin UI and its admin data both loaded.
 */
@ExtendWith(UiBrowser.FailureCapture.class)
class LdapAdminUiTest extends AbstractLdapIntegrationTest implements UiBrowser.Holder {

    /** Seeded by AuthorizationTestDataInitializer (graph.test.seed-data in the test config). */
    private static final String SEEDED_ITEM_TYPE = "AclTestUnmarkedDoc";

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        TestDatabases.registerFresh(registry, "LdapAdminUiTest");
        registry.add("graph.security.identity.auto-provision.enabled", () -> "false");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private UserStore userStore;

    private UiBrowser browser;

    @Override
    public UiBrowser uiBrowser() {
        return browser;
    }

    @BeforeEach
    void openBrowser() {
        browser = new UiBrowser(port);
    }

    @AfterEach
    void closeBrowser(TestInfo testInfo) {
        browser.close(getClass().getSimpleName() + "-" + testInfo.getTestMethod().orElseThrow().getName());
    }

    @Test
    void anNtrlocAdmin_signingInThroughLdap_getsTheAdminUi() {
        userStore.createUser("Admin User", "admin.user@example.org", true);

        browser.openAdminUiAs("admin.user", LDAP_PASSWORD, "/schema");

        SchemaPage schema = SchemaPage.of(browser.driver());
        browser.await().until(d -> schema.itemTypeNames().contains(SEEDED_ITEM_TYPE));
    }

    @Test
    void aNonAdmin_signingInThroughLdap_isForbiddenFromTheAdminUi() {
        userStore.createUser("Plain User", "plain.user@example.org", false);

        browser.openAdminUiAs("plain.user", LDAP_PASSWORD, "/schema");

        assertThat(browser.driver().getPageSource()).contains("403");
        assertThat(browser.driver().findElements(By.cssSelector("schema-view"))).isEmpty();
    }
}
