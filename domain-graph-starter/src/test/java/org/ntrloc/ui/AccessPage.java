/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import java.time.Duration;
import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * The Access view: the Users and Groups lists, the selected user's or group's detail tabs (Info /
 * Tokens, Group membership, Info / Members, Roles), and the dialogs they open.
 */
class AccessPage {

    private static final By DETAIL = By.cssSelector("user-detail-view");
    private static final By DIALOG = By.cssSelector("dialog-view[role='dialog']");
    private static final By CONFIRM = By.cssSelector("modal-popup-view[role='alertdialog']");

    private final WebDriver driver;

    private AccessPage(WebDriver driver) {
        this.driver = driver;
    }

    static AccessPage of(WebDriver driver) {
        var page = new AccessPage(driver);
        page.await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("access-view")));
        return page;
    }

    // --- Lists and tabs ---

    AccessPage section(String label) {
        driver.findElement(By.xpath("//access-view/tab-view/tab-view-tabs/button[normalize-space()='" + label + "']")).click();
        await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("access-list")));
        return this;
    }

    /** Selects a user or group in the list and waits for its detail. */
    AccessPage select(String label) {
        driver.findElement(By.xpath("//access-list//button[.//span[contains(concat(' ', @class, ' '), ' access-list-label ') and normalize-space()='" + label + "']]")).click();
        await().until(d -> heading().equals(label));
        return this;
    }

    List<String> listed() {
        return driver.findElements(By.cssSelector("access-list .access-list-label")).stream().map(WebElement::getText).toList();
    }

    String heading() {
        return driver.findElements(By.cssSelector("user-detail-header h2")).stream().findFirst().map(WebElement::getText).orElse("");
    }

    List<String> headerBadges() {
        return driver.findElements(By.cssSelector("user-detail-header span")).stream().map(WebElement::getText).toList();
    }

    AccessPage detailTab(String label) {
        detail().findElement(By.xpath("./tab-view/tab-view-tabs/button[normalize-space()='" + label + "']")).click();
        return this;
    }

    String draftNote() {
        return detail().findElements(By.cssSelector(".access-draft-note")).stream().findFirst().map(WebElement::getText).orElse("");
    }

    boolean hasButton(String label) {
        return !detail().findElements(By.xpath(".//button[normalize-space()='" + label + "']")).isEmpty();
    }

    AccessPage click(String label) {
        detail().findElement(By.xpath(".//button[normalize-space()='" + label + "']")).click();
        return this;
    }

    /** Replaces the text of the detail's (or open dialog's) input labelled `name`. */
    AccessPage type(String name, String value) {
        WebElement scope = dialogOpen() ? dialog() : detail();
        WebElement input = scope.findElement(By.xpath(".//input-control[.//span[@class='input-control-name' and normalize-space()='" + name + "']]//input"));
        input.sendKeys(Keys.chord(Keys.COMMAND, "a"), Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        input.sendKeys(value);
        return this;
    }

    String messages() {
        return String.join("\n", detail().findElements(By.cssSelector(".user-dialog-message, .group-overview-message"))
                .stream().map(WebElement::getText).toList());
    }

    AccessPage toggleSwitch(String name) {
        detail().findElement(By.cssSelector("button[role='switch'][aria-label='" + name + "']")).click();
        return this;
    }

    /** Answers the open OK/Cancel confirmation. */
    AccessPage confirm(boolean ok) {
        WebElement popup = await().until(ExpectedConditions.visibilityOfElementLocated(CONFIRM));
        popup.findElement(By.xpath(".//button[normalize-space()='" + (ok ? "OK" : "Cancel") + "']")).click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(CONFIRM));
        return this;
    }

    // --- Dialogs ---

    boolean dialogOpen() {
        return !driver.findElements(DIALOG).isEmpty();
    }

    WebElement dialog() {
        return await().until(ExpectedConditions.visibilityOfElementLocated(DIALOG));
    }

    String dialogText() {
        return dialog().getText();
    }

    boolean dialogButtonEnabled(String label) {
        return dialog().findElement(By.xpath(".//button[normalize-space()='" + label + "']")).isEnabled();
    }

    AccessPage dialogButton(String label) {
        dialog().findElement(By.xpath(".//button[normalize-space()='" + label + "']")).click();
        return this;
    }

    AccessPage dialogChoose(String popoverName, String option) {
        WebElement dialog = dialog();
        dialog.findElement(By.xpath(".//popover-button[.//span[@class='input-control-name' and normalize-space()='" + popoverName + "']]/button")).click();
        dialog.findElement(By.xpath(".//ul[@role='listbox']//button[normalize-space()='" + option + "']")).click();
        return this;
    }

    void awaitDialogClosed() {
        await().until(ExpectedConditions.invisibilityOfElementLocated(DIALOG));
    }

    // --- Rows: tokens and members ---

    List<String> rows() {
        return detail().findElements(By.cssSelector(".access-rows .access-row-main > span:first-child")).stream().map(WebElement::getText).toList();
    }

    AccessPage rowAction(String ariaLabel) {
        detail().findElement(By.cssSelector("button[aria-label='" + ariaLabel + "']")).click();
        return this;
    }

    /** Picks `option` from the detail's popover button showing `summary` (e.g. "Add member"). */
    AccessPage choose(String summary, String option) {
        detail().findElement(By.xpath(".//button[contains(@class,'popover-button-trigger') and normalize-space()='" + summary + "']")).click();
        detail().findElement(By.xpath(".//ul[@role='listbox']//button[normalize-space()='" + option + "']")).click();
        return this;
    }

    // --- Checkbox trees: group membership, a group's parent ---

    /**
     * Scrolled to the middle of its list first: with many groups the tree runs past the viewport, and a checkbox at the
     * very edge is covered by whatever sits below it.
     */
    AccessPage tick(String label) {
        WebElement box = checkbox(label);
        ((org.openqa.selenium.JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block: 'center'})", box);
        box.click();
        return this;
    }

    boolean ticked(String label) {
        return checkbox(label).isSelected();
    }

    boolean tickable(String label) {
        return checkbox(label).isEnabled();
    }

    private WebElement checkbox(String label) {
        return driver.findElement(By.xpath("//label[contains(@class,'checkbox-tree-label') and normalize-space()='" + label + "']/input"));
    }

    /** Opens the "Parent group" picker (in edit mode) and ticks a group in it. */
    AccessPage chooseParent(String group) {
        detail().findElement(By.xpath(".//popover-button[.//span[@class='input-control-name' and normalize-space()='Parent group']]/button")).click();
        return tick(group);
    }

    // --- Roles ---

    /** A role on the Roles tab: its item type, name, kind, and how it's held ("Directly", "Through …"). */
    record HeldRole(String itemType, String name, String kind, String how) {}

    /** The roles the Roles tab lists, in order; waits for it to load. */
    List<HeldRole> heldRoles() {
        WebElement tab = await().until(ExpectedConditions.presenceOfNestedElementLocatedBy(DETAIL, By.cssSelector("held-roles")));
        return tab.findElements(By.cssSelector("tbody.held-roles-type")).stream().flatMap(type -> {
            String itemType = type.findElement(By.cssSelector("h3")).getText();
            return type.findElements(By.xpath("./tr[td]")).stream().map(row -> {
                List<WebElement> cells = row.findElements(By.cssSelector("td"));
                return new HeldRole(itemType, cells.get(0).getText(), cells.get(1).getText(), cells.get(2).getText());
            });
        }).toList();
    }

    /** Opens a role from the Roles tab, by name: the Access view's Roles tab shows it. */
    void openHeldRole(String name) {
        detail().findElement(By.xpath(".//held-roles//button[contains(@class,'held-roles-name') and normalize-space()='" + name + "']")).click();
    }

    /** What the current draft marks as changed: the text of each element carrying a modified dot (the sidebar link, a tab, a list entry). */
    List<String> modified() {
        return driver.findElements(By.cssSelector(".modified-dot")).stream()
                .map(dot -> dot.findElement(By.xpath("..")).getText().trim()).toList();
    }

    /** Like modified(), for the marks that say live has moved underneath a change ("needs reconciling"). */
    List<String> needingReconciling() {
        return marked("reconcile");
    }

    /** Like modified(), for the marks that say live changed something here ("changed in live"). */
    List<String> changedInLive() {
        return marked("notice");
    }

    private List<String> marked(String kind) {
        return driver.findElements(By.cssSelector(".modified-dot[data-kind='" + kind + "']")).stream()
                .map(dot -> dot.findElement(By.xpath("..")).getText().replaceAll("\\s+", " ").trim()).toList();
    }

    /** The group's "Parent group" field, as it reads (out of edit mode too). */
    String parentGroup() {
        return detail().findElement(By.xpath(".//popover-button[.//span[@class='input-control-name' and normalize-space()='Parent group']]"
                + "//span[@class='popover-button-value' or @class='popover-button-trigger-label']")).getText().trim();
    }

    /** Whether the list shows this group struck through (one the draft deletes). */
    boolean struckThrough(String label) {
        return !driver.findElements(By.xpath("//access-list//span[contains(@class,'access-list-deleted') and normalize-space()='" + label + "']")).isEmpty();
    }

    /** The detail's items to reconcile with live, each as its text (words, live changes, choices). */
    List<String> reconcileItems() {
        return detail().findElements(By.cssSelector("reconcile-item")).stream().map(e -> e.getText().replaceAll("\\s+", " ").trim()).toList();
    }

    /** Settles the detail's item to reconcile with the choice labelled `choice`. */
    AccessPage settle(String choice) {
        detail().findElement(By.xpath(".//reconcile-item//button[normalize-space()='" + choice + "']")).click();
        return this;
    }

    /** The detail's "Changed in live" panel, or "" when there's none. */
    String liveNotices() {
        return detail().findElements(By.cssSelector("live-notices")).stream().findFirst().map(WebElement::getText).orElse("");
    }

    /** Acknowledges the first notice in the detail's "Changed in live" panel. */
    AccessPage acknowledgeFirstNotice() {
        detail().findElement(By.xpath(".//live-notices//li[1]//button[normalize-space()='Acknowledge']")).click();
        return this;
    }

    private WebElement detail() {
        return await().until(ExpectedConditions.visibilityOfElementLocated(DETAIL));
    }

    WebDriverWait await() {
        /** A re-render can replace an element while a wait is reading it; try again rather than fail. */
        var wait = new WebDriverWait(driver, Duration.ofSeconds(15));
        wait.ignoring(org.openqa.selenium.StaleElementReferenceException.class);
        return wait;
    }
}
