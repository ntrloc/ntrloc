/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import java.util.List;
import java.util.UUID;

import org.ntrloc.ui.UiBrowser;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;

/** The admin UI's Peering screen, in one domain's browser. */
final class PeeringPage {

    private static final By DIALOG = By.cssSelector("dialog-view");
    private static final By CONFIRMATION = By.cssSelector("modal-popup-view");

    private final UiBrowser browser;
    private final WebDriver driver;

    private PeeringPage(UiBrowser browser) {
        this.browser = browser;
        this.driver = browser.driver();
    }

    static PeeringPage open(UiBrowser browser) {
        browser.openAdminUi("/peering");
        return shown(browser);
    }

    /** The screen the browser is on now (come from a link). */
    static PeeringPage shown(UiBrowser browser) {
        PeeringPage page = new PeeringPage(browser);
        browser.await().until(ExpectedConditions.textToBePresentInElementLocated(By.cssSelector("peering-view"), "This domain"));
        return page;
    }

    String shownAs() {
        return driver.findElement(By.xpath("//input-control[.//*[normalize-space()='Known to peers as']]//*[@class='input-control-value']")).getText();
    }

    // ---- Adding a peer, or changing what's lent to one

    PeeringPage addPeer(String url) {
        button(driver.findElement(By.tagName("peering-view")), "Add peer").click();
        browser.await().until(ExpectedConditions.visibilityOfElementLocated(DIALOG))
                .findElement(By.cssSelector("input.input-control-field")).sendKeys(url);
        return this;
    }

    /** What the dialog says of the peer's ability to hold copies, once it's asked the peer. */
    String copiesNote() {
        return browser.await().until(d -> d.findElements(By.cssSelector("dialog-view p.peering-hint")).stream()
                .map(WebElement::getText).filter(text -> text.contains("copies of what's lent")).findFirst().orElse(null));
    }

    boolean copiesOffered(String type) {
        return sendChoice(type).findElement(By.cssSelector("option[value='MATERIALIZED']")).isEnabled();
    }

    PeeringPage send(String type, String what) {
        new Select(sendChoice(type)).selectByVisibleText(what);
        return this;
    }

    PeeringPage toggleAccess(String type) {
        dialog().findElement(By.cssSelector("button[aria-label='Let them see " + type + "']")).click();
        return this;
    }

    String choiceOf(String type) {
        return choice(type).findElement(By.className("peering-choice-result")).getText();
    }

    List<String> problems() {
        return dialog().findElements(By.cssSelector("p.peering-message")).stream().map(WebElement::getText).toList();
    }

    /** What the change would do if they accept it, type by type. */
    List<String> ifTheyAccept() {
        return dialog().findElements(By.cssSelector("peering-proposal li")).stream().map(WebElement::getText).toList();
    }

    boolean canSubmit() {
        return dialog().findElement(By.cssSelector("dialog-actions button:last-child")).isEnabled();
    }

    void submit() {
        dialog().findElement(By.cssSelector("dialog-actions button:last-child")).click();
        browser.await().until(ExpectedConditions.invisibilityOfElementLocated(DIALOG));
    }

    /** Submits what the peer can't be asked; why, as the dialog says. */
    String submitRefused() {
        dialog().findElement(By.cssSelector("dialog-actions button:last-child")).click();
        return browser.await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("dialog-view p.peering-error"))).getText();
    }

    void cancel() {
        button(dialog(), "Cancel").click();
        browser.await().until(ExpectedConditions.invisibilityOfElementLocated(DIALOG));
    }

    // ---- Relationships

    /** One relationship's row, found by its id, once it's shown. */
    Row row(UUID relationshipId) {
        By row = By.xpath("//peering-row[.//span[contains(@class,'peering-id') and contains(normalize-space(), '" + relationshipId + "')]]");
        return new Row(browser.await().until(ExpectedConditions.visibilityOfElementLocated(row)), row);
    }

    /** Asks to make a decision, and answers the confirmation with OK; what it asked. */
    String confirm() {
        WebElement confirmation = browser.await().until(ExpectedConditions.visibilityOfElementLocated(CONFIRMATION));
        String asked = confirmation.findElement(By.className("modal-popup-message")).getText();
        button(confirmation, "OK").click();
        browser.await().until(ExpectedConditions.invisibilityOfElementLocated(CONFIRMATION));
        return asked;
    }

    String done() {
        return browser.await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("p.peering-done"))).getText();
    }

    String failed() {
        return browser.await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("peering-view p.peering-error"))).getText();
    }

    /** Past relationships, opened: each one's row text. */
    List<String> past() {
        WebElement past = browser.await().until(ExpectedConditions.visibilityOfElementLocated(By.tagName("peering-past")));
        WebElement toggle = past.findElement(By.className("collapsible-card-toggle"));
        if (!"true".equals(toggle.getAttribute("aria-expanded"))) toggle.click();
        return browser.await().until(d -> {
            List<String> rows = past.findElements(By.tagName("peering-row")).stream().map(WebElement::getText).toList();
            return rows.isEmpty() ? null : rows;
        });
    }

    final class Row {
        private final By locator;

        private Row(WebElement element, By locator) {
            this.locator = locator;
        }

        private WebElement element() {
            return driver.findElement(locator);
        }

        String status() {
            return element().findElement(By.cssSelector("peering-row-header > .peering-status")).getText();
        }

        /** Waits for the row's status to read as given. */
        Row awaitStatus(String status) {
            browser.await().until(d -> status.equals(status()));
            return this;
        }

        String text() {
            return element().getText();
        }

        List<String> fingerprints() {
            return element().findElements(By.cssSelector("peering-detail code")).stream().map(WebElement::getText).toList();
        }

        /** The grants table, a row per type: "type sent can-see". */
        List<String> grants() {
            return element().findElements(By.cssSelector("table.peering-grants tbody tr")).stream().map(WebElement::getText).toList();
        }

        String proposal() {
            return browser.await().until(d -> {
                var proposals = element().findElements(By.cssSelector("peering-proposal"));
                return proposals.isEmpty() ? null : proposals.getFirst().getText();
            });
        }

        Row click(String label) {
            browser.await().until(d -> button(element(), label).isEnabled());
            button(element(), label).click();
            return this;
        }

        boolean has(String label) {
            return !element().findElements(buttonLabelled(label)).isEmpty();
        }

        /** How sending to its peer is going, once it says. */
        String delivery() {
            return shown(By.cssSelector("[data-testid='peering-delivery']"));
        }

        /** What it says of the relationship's problems on Operations, once it says. */
        String problems() {
            return shown(By.cssSelector("[data-testid='peering-problems']"));
        }

        void seeProblems() {
            element().findElement(By.cssSelector("[data-testid='peering-problems'] a")).click();
        }

        private String shown(By part) {
            return browser.await().until(d -> {
                var found = element().findElements(part);
                return found.isEmpty() ? null : found.getFirst().getText();
            });
        }
    }

    // ---- Maintenance

    /** Takes peering down here, telling peers this (and not when it's back). */
    PeeringPage takeDownForMaintenance(String note) {
        maintenance().findElement(buttonLabelled("Take down for maintenance")).click();
        maintenance().findElement(By.cssSelector("input[aria-label='What to tell them']")).sendKeys(note);
        maintenance().findElement(buttonLabelled("Take down")).click();
        browser.await().until(d -> "true".equals(maintenance().getAttribute("data-on")));
        return this;
    }

    String maintenanceText() {
        return maintenance().getText();
    }

    void bringBack() {
        maintenance().findElement(buttonLabelled("Bring back")).click();
        browser.await().until(d -> maintenance().getAttribute("data-on") == null);
    }

    private WebElement maintenance() {
        return driver.findElement(By.cssSelector("[data-testid='peering-maintenance']"));
    }

    private WebElement dialog() {
        return driver.findElement(DIALOG);
    }

    private WebElement choice(String type) {
        return dialog().findElement(By.xpath(".//peering-choice[span[contains(@class,'peering-name') and normalize-space()='" + type + "']]"));
    }

    private WebElement sendChoice(String type) {
        return dialog().findElement(By.cssSelector("select[aria-label='What they receive of " + type + "']"));
    }

    private static By buttonLabelled(String label) {
        return By.xpath(".//button[normalize-space()='" + label + "']");
    }

    private static WebElement button(WebElement within, String label) {
        return within.findElement(buttonLabelled(label));
    }
}
