/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.extension.ExtendWith;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Base for Selenium tests of the React admin UI (ntrloc-admin-ui), driving a {@link UiBrowser}.
 *
 * Tests sign in through the real login page as real local users (createLocalAdmin), exactly as a
 * person would -- nothing about authentication is stubbed. A browser session takes a while to
 * start and sign in, so each test class keeps one, signed in as its own admin (admin()) the first
 * time a test asks; later tests in the class reuse it, each starting from a full page load with
 * the page's storage cleared. Signing in as anyone else signs the session in afresh.
 *
 * Shares AbstractIntegrationTest's application context (TestApplication scans UI hosting, and the
 * /admin mount is in the test application.yml): a second context against the same Postgres
 * container would re-run startup seeding and break every integration test after it.
 */
@ExtendWith(UiBrowser.FailureCapture.class)
public abstract class AbstractUiIntegrationTest extends AbstractIntegrationTest implements UiBrowser.Holder {

    protected static final String ADMIN_UI_PATH = UiBrowser.ADMIN_UI_PATH;

    /** A real local account: what a person would type into the login form, plus its user id. */
    protected record LocalUser(UUID id, String email, String password) {
    }

    @LocalServerPort
    private int port;

    @Autowired
    private UserStore userStore;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    /** Per test class (see the class comment); JUnit runs test classes one after another. */
    private static UiBrowser browser;
    private static LocalUser admin;
    private static LocalUser signedInAs;

    protected WebDriver driver;

    protected UiTestData testData;

    @Override
    public UiBrowser uiBrowser() {
        return browser;
    }

    @BeforeEach
    void openBrowser() {
        testData = new UiTestData(schemaService, coordinator, userStore);
        if (browser == null) {
            browser = new UiBrowser(port);
        }
        driver = browser.driver();
    }

    @AfterEach
    void saveCoverage(TestInfo testInfo) {
        browser.writeCoverage(testInfo.getTestClass().orElseThrow().getSimpleName() + "-"
                + testInfo.getTestMethod().orElseThrow().getName());
    }

    @AfterAll
    static void closeBrowser() {
        if (browser != null) {
            browser.quit();
        }
        browser = null;
        admin = null;
        signedInAs = null;
    }

    /** This test class's own admin, created the first time a test asks for it. */
    protected LocalUser admin() {
        if (admin == null) {
            admin = createLocalAdmin();
        }
        return admin;
    }

    /** Creates a real admin with local credentials, the same way LocalAccountSeeder does. */
    protected LocalUser createLocalAdmin() {
        String email = "ui-admin-" + UUID.randomUUID() + "@example.com";
        String password = UUID.randomUUID().toString();
        var user = userStore.createUser("UI Test Admin", email, true);
        userStore.createLocalCredentials(user.id(), "{bcrypt}" + new BCryptPasswordEncoder().encode(password));
        return new LocalUser(user.id(), email, password);
    }

    /**
     * Opens an admin UI page signed in as this user: through the login page (see
     * {@link UiBrowser#openAdminUiAs}), unless the browser is already signed in as them.
     */
    protected void openAdminUiAs(LocalUser user, String path) {
        if (user.equals(signedInAs)) {
            browser.openAdminUi(path);
            return;
        }
        browser.openAdminUiAs(user.email(), user.password(), path);
        signedInAs = user;
    }

    /** Opens the default UI signed in as this user, as openAdminUiAs does the admin UI's pages. */
    protected void openDefaultUiAs(LocalUser user) {
        if (user.equals(signedInAs)) {
            browser.openDefaultUi();
            return;
        }
        browser.openDefaultUiAs(user.email(), user.password());
        signedInAs = user;
    }

    /** After a test signs the browser out: whoever opens a page next signs in afresh. */
    protected static void forgetSignIn() {
        signedInAs = null;
    }

    protected String serverUrl(String path) {
        return browser.serverUrl(path);
    }

    protected WebDriverWait await() {
        return browser.await();
    }

    /** See {@link UiBrowser#writeCoverage}. */
    protected void writeCoverage(String name) {
        browser.writeCoverage(name);
    }

    /** Discards every open changeset, each from where it's worked on: its sandbox while attached, live otherwise. */
    protected static void discardOpenChangesets(org.ntrloc.graph.configuration.changeset.ChangesetService changesets,
                                                org.ntrloc.graph.configuration.changeset.ChangesetApplyService apply, org.ntrloc.graph.security.identity.principal.NtrlocPrincipal admin) {
        changesets.openChangesets(admin).forEach(c -> apply.discard(scopeOf(changesets, c, admin)));
    }

    /** The scope a changeset is worked on in: through its sandbox while attached, from live otherwise. */
    protected static org.ntrloc.graph.configuration.changeset.ChangesetScope scopeOf(org.ntrloc.graph.configuration.changeset.ChangesetService changesets,
                                                                       org.ntrloc.graph.configuration.changeset.ChangesetRecord changeset,
                                                                       org.ntrloc.graph.security.identity.principal.NtrlocPrincipal admin) {
        return new org.ntrloc.graph.configuration.changeset.ChangesetScope(changeset, admin,
                changesets.attachmentOf(changeset.id()).map(org.ntrloc.graph.configuration.changeset.ChangesetAttachments.Attachment::sandboxId).orElse(null));
    }
}
