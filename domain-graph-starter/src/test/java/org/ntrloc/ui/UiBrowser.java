/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.UnexpectedAlertBehaviour;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.logging.LogType;
import org.openqa.selenium.remote.LocalFileDetector;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testcontainers.Testcontainers;
import org.testcontainers.selenium.BrowserWebDriverContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * One test's browser session against the React UIs -- the admin UI (ntrloc-admin-ui) and the default UI
 * (ntrloc-default-ui) -- for any Spring context a Selenium test runs in -- AbstractUiIntegrationTest's
 * shared one, or a test with its own (an LDAP-enabled one, e.g.). The browser runs in a container and
 * reaches the server through host.testcontainers.internal. Each UI is served from its Istanbul-instrumented
 * build in its target/dist-coverage/ (npm run build:coverage), and each page's window.__coverage__ is
 * written to the target/coverage-data/ of the UI that served it, for that UI's npm run coverage:report to
 * merge into an LCOV file.
 *
 * The browser container is a JVM-wide singleton, like the Postgres ones. A failing test leaves a
 * screenshot, the page's HTML, the browser console and the server's log in target/ui-test-failures/ (see
 * FailureCapture).
 */
public final class UiBrowser {

    public static final String ADMIN_UI_PATH = "/admin";
    public static final String DEFAULT_UI_PATH = "/ui";
    private static final Path ADMIN_UI_DIR = Path.of("..", "ntrloc-admin-ui").toAbsolutePath().normalize();
    private static final Path DEFAULT_UI_DIR = Path.of("..", "ntrloc-default-ui").toAbsolutePath().normalize();
    private static final Path FAILURE_OUTPUT_DIR = Path.of("target", "ui-test-failures").toAbsolutePath();
    /** Multi-arch (unlike selenium/standalone-chrome), so it runs natively on Apple Silicon too. */
    private static final DockerImageName BROWSER_IMAGE = DockerImageName
            .parse("selenium/standalone-chromium:4.43.0-20260404")
            .asCompatibleSubstituteFor("selenium/standalone-chrome");

    private static final BrowserWebDriverContainer BROWSER = new BrowserWebDriverContainer(BROWSER_IMAGE)
            .withAccessToHost(true)
            .withEnv("SE_SCREEN_WIDTH", "1600")
            .withEnv("SE_SCREEN_HEIGHT", "1000");

    static {
        for (Path ui : List.of(ADMIN_UI_DIR, DEFAULT_UI_DIR)) {
            Path build = ui.resolve("target/dist-coverage");
            if (!Files.isRegularFile(build.resolve("index.html"))) {
                throw new IllegalStateException("No instrumented UI build at " + build + " -- run `npm run build:coverage` in "
                        + ui.getFileName() + ", or a Maven build without -DskipUiTests");
            }
        }
        BROWSER.start();
    }

    /** Implemented by test classes that hold a UiBrowser, so FailureCapture can find it. */
    public interface Holder {
        UiBrowser uiBrowser();
    }

    private final int port;
    private final WebDriver driver;

    /** Opens a browser session against the server on this port. */
    public UiBrowser(int port) {
        this(port, List.of());
    }

    /**
     * Opens a browser session that also treats these plain-HTTP origins as secure, as Chrome does
     * localhost on its own -- so it keeps cookies marked Secure from, e.g., an identity provider
     * running in another container.
     */
    public UiBrowser(int port, List<String> originsTreatedAsSecure) {
        this.port = port;
        Testcontainers.exposeHostPorts(port);
        // A typical desktop window; Chrome's default in the container is narrow enough to squeeze table columns down to
        // nothing.
        ChromeOptions options = new ChromeOptions().addArguments("--window-size=1600,1000");
        if (!originsTreatedAsSecure.isEmpty()) {
            options.addArguments("--unsafely-treat-insecure-origin-as-secure=" + String.join(",", originsTreatedAsSecure));
        }
        options.setCapability("goog:loggingPrefs", Map.of(LogType.BROWSER, "ALL"));
        // A session can outlive one test (AbstractUiIntegrationTest keeps one per class), and a test
        // can end with unsaved edits -- leaving the page then asks "Leave site?", which nobody's there
        // to answer.
        options.setUnhandledPromptBehaviour(UnexpectedAlertBehaviour.ACCEPT);
        RemoteWebDriver remote = new RemoteWebDriver(BROWSER.getSeleniumAddress(), options);
        // A file chosen in a file input is on this machine; the browser's container gets a copy.
        remote.setFileDetector(new LocalFileDetector());
        driver = remote;
    }

    private UiBrowser(UiBrowser window, int port) {
        this.port = port;
        Testcontainers.exposeHostPorts(port);
        this.driver = window.driver;
    }

    /**
     * This same browser, with its cookies, pointed at the server on another port. Each system names its cookies for
     * itself (SystemIdentity), so the browser stays signed in to both.
     *
     * @param otherPort the other server's port
     * @return the browser, at that server
     */
    public UiBrowser at(int otherPort) {
        return new UiBrowser(this, otherPort);
    }

    public WebDriver driver() {
        return driver;
    }

    /**
     * Signs out from whatever ntrloc page is open, as the UIs' Logout does (csrf.js): the sign-out form posted with
     * the CSRF token from this system's CSRF cookie, whose name /api/branding gives. For a page with no Logout of its
     * own, such as a non-admin's.
     */
    public void signOut() {
        ((JavascriptExecutor) driver).executeAsyncScript("""
                const done = arguments[arguments.length - 1];
                fetch('/api/branding', { credentials: 'same-origin' }).then((res) => res.json()).then(({ csrfCookie }) => {
                  const prefix = csrfCookie + '=';
                  const cookie = document.cookie.split('; ').find((c) => c.startsWith(prefix));
                  const form = document.createElement('form');
                  form.method = 'post';
                  form.action = '/logout';
                  const field = document.createElement('input');
                  field.type = 'hidden';
                  field.name = '_csrf';
                  field.value = cookie ? decodeURIComponent(cookie.slice(prefix.length)) : '';
                  form.appendChild(field);
                  document.body.appendChild(form);
                  done();
                  form.submit();
                });
                """);
    }

    public String serverUrl(String path) {
        return "http://host.testcontainers.internal:" + port + path;
    }

    public WebDriverWait await() {
        return UiWait.of(driver);
    }

    /**
     * Requests an admin UI page, signs in on the login page the server redirects to, and waits to
     * land back on the requested page. Any session the browser already had is dropped first.
     */
    public void openAdminUiAs(String username, String password, String path) {
        signInTo(serverUrl(ADMIN_UI_PATH + path), username, password, true);
    }

    /**
     * As openAdminUiAs, but keeping whatever sessions the browser holds at other systems on this host: each names its
     * cookies for itself, so this server's sign-in leaves theirs alone.
     *
     * @param username who signs in
     * @param password their password
     * @param path the admin UI page to land on
     */
    public void openAdminUiAlsoAs(String username, String password, String path) {
        signInTo(serverUrl(ADMIN_UI_PATH + path), username, password, false);
    }

    /** As openAdminUiAs, for the default UI's page (DEFAULT_UI_PATH). */
    public void openDefaultUiAs(String username, String password) {
        signInTo(serverUrl(DEFAULT_UI_PATH + "/"), username, password, true);
    }

    /** Requests a page, signs in on the login page the server redirects to, and waits to land back on it. */
    private void signInTo(String url, String username, String password, boolean signedOutEverywhere) {
        if (signedOutEverywhere && driver.getCurrentUrl().startsWith("http")) {
            driver.manage().deleteAllCookies();
        }
        restartLogCapture();
        driver.get(url);
        await().until(ExpectedConditions.visibilityOfElementLocated(By.name("username"))).sendKeys(username);
        driver.findElement(By.name("password")).sendKeys(password);
        driver.findElement(By.name("password")).submit();
        // Spring Security returns to the saved request with "?continue" appended.
        await().until(ExpectedConditions.urlMatches("^" + Pattern.quote(url) + "(\\?.*)?$"));
    }

    /**
     * What a failure captures (see FailureCapture) starts from here: reading the browser's console log empties it, and
     * the server's log is collected afresh.
     */
    private void restartLogCapture() {
        driver.manage().logs().get(LogType.BROWSER);
        ServerLogCapture.restart();
    }

    /**
     * window.__coverage__ is reset by every full page load, so a test that navigates with
     * driver.get() more than once must call this (with a distinct name) before each one.
     */
    public void writeCoverage(String name) {
        Object coverage = ((JavascriptExecutor) driver)
                .executeScript("return window.__coverage__ ? JSON.stringify(window.__coverage__) : null");
        if (coverage == null) {
            return;
        }
        // The UI the page is from: its own coverage only.
        String path = java.net.URI.create(driver.getCurrentUrl()).getPath();
        Path output = (path.equals(DEFAULT_UI_PATH) || path.startsWith(DEFAULT_UI_PATH + "/") ? DEFAULT_UI_DIR : ADMIN_UI_DIR)
                .resolve("target/coverage-data");
        try {
            Files.createDirectories(output);
            Files.writeString(output.resolve(name + ".json"), coverage.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Loads an admin UI page in the session the browser is already signed in to, starting it from
     * scratch: a full page load, with nothing left in the page's own storage.
     */
    public void openAdminUi(String path) {
        openFresh(serverUrl(ADMIN_UI_PATH + path));
    }

    /** As openAdminUi, for the default UI's page. */
    public void openDefaultUi() {
        openFresh(serverUrl(DEFAULT_UI_PATH + "/"));
    }

    private void openFresh(String url) {
        ((JavascriptExecutor) driver).executeScript("localStorage.clear(); sessionStorage.clear()");
        restartLogCapture();
        driver.get(url);
        await().until(ExpectedConditions.urlMatches("^" + Pattern.quote(url) + "(\\?.*)?$"));
    }

    /** Writes this session's coverage under the given name, then closes the browser. */
    public void close(String coverageName) {
        try {
            writeCoverage(coverageName);
        } finally {
            quit();
        }
    }

    public void quit() {
        driver.quit();
    }

    /**
     * Saves what the browser showed when a test failed. Runs before @AfterEach closes the browser,
     * which a TestWatcher wouldn't.
     */
    public static class FailureCapture implements TestExecutionExceptionHandler {

        @Override
        public void handleTestExecutionException(ExtensionContext context, Throwable failure) throws Throwable {
            UiBrowser browser = ((Holder) context.getRequiredTestInstance()).uiBrowser();
            if (browser != null) {
                try {
                    capture(browser.driver, FAILURE_OUTPUT_DIR.resolve(context.getRequiredTestClass().getSimpleName() + "-"
                            + context.getRequiredTestMethod().getName()));
                } catch (Exception e) {
                    failure.addSuppressed(e);
                }
            }
            throw failure;
        }

        private static void capture(WebDriver driver, Path dir) throws IOException {
            Files.createDirectories(dir);
            Files.write(dir.resolve("screenshot.png"), ((TakesScreenshot) driver).getScreenshotAs(OutputType.BYTES));
            Files.writeString(dir.resolve("page.html"), driver.getPageSource());
            Files.writeString(dir.resolve("browser.txt"), "URL: " + driver.getCurrentUrl()
                    + "\nWindow: " + ((JavascriptExecutor) driver).executeScript("return innerWidth + 'x' + innerHeight") + "\n");
            Files.writeString(dir.resolve("console.log"), driver.manage().logs().get(LogType.BROWSER).getAll().stream()
                    .map(entry -> Instant.ofEpochMilli(entry.getTimestamp()) + " " + entry.getLevel() + " " + entry.getMessage())
                    .collect(Collectors.joining("\n")));
            Files.writeString(dir.resolve("server.log"), String.join("\n", ServerLogCapture.lines()));
        }
    }
}
