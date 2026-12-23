/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import java.time.Duration;
import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * The header's two switches -- the changeset this tab works in, and the sandbox it's in -- and the dialogs they open:
 * start, choose, review, apply or discard a changeset; start, choose, close a sandbox and manage its participants.
 */
class WorkspaceSwitchPage {

    private static final By CHANGESET_TRIGGER = By.cssSelector("changeset-switch .popover-button-trigger");
    private static final By SANDBOX_TRIGGER = By.cssSelector("sandbox-switch .popover-button-trigger");
    private static final By DIALOG = By.cssSelector("dialog-view[role='dialog']");

    private final WebDriver driver;

    private WorkspaceSwitchPage(WebDriver driver) {
        this.driver = driver;
    }

    /** For an admin, who has both switches. */
    static WorkspaceSwitchPage of(WebDriver driver) {
        var page = new WorkspaceSwitchPage(driver);
        page.await().until(ExpectedConditions.elementToBeClickable(CHANGESET_TRIGGER));
        page.await().until(ExpectedConditions.elementToBeClickable(SANDBOX_TRIGGER));
        return page;
    }

    /** What the changeset switch shows: "Live", or "CHANGESET {name}". */
    String changeset() {
        return label(CHANGESET_TRIGGER);
    }

    /** What the sandbox switch shows: "No sandbox", or "SANDBOX {name}". */
    String sandbox() {
        return label(SANDBOX_TRIGGER);
    }

    private String label(By trigger) {
        return driver.findElement(trigger).getText().replaceAll("\\s+", " ").trim();
    }

    boolean headerMarked() {
        return driver.findElement(By.cssSelector("layout-navbar")).getAttribute("data-draft") != null;
    }

    private WebElement open(By trigger, String options) {
        WebElement element = await().until(ExpectedConditions.elementToBeClickable(trigger));
        if (!"true".equals(element.getAttribute("aria-expanded"))) element.click();
        return await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector(options)));
    }

    private WebElement openChangesetMenu() {
        return open(CHANGESET_TRIGGER, "changeset-switch draft-mode-options");
    }

    private WebElement openSandboxMenu() {
        return open(SANDBOX_TRIGGER, "sandbox-switch draft-mode-options");
    }

    private void changesetAction(String label) {
        openChangesetMenu().findElement(By.xpath(".//button[normalize-space()='" + label + "']")).click();
    }

    private void sandboxAction(String label) {
        openSandboxMenu().findElement(By.xpath(".//button[normalize-space()='" + label + "']")).click();
    }

    /** The header's count of unapplied changesets, while live; "" when there's none to show. */
    String changesetCount() {
        return driver.findElements(By.cssSelector(".changeset-count")).stream().findFirst().map(WebElement::getText).orElse("");
    }

    /** The changeset switch's list: "Live" and each open changeset's name. */
    List<String> changesetChoices() {
        List<String> names = openChangesetMenu().findElements(By.cssSelector("ul[role='listbox'] button")).stream().map(WebElement::getText).toList();
        driver.findElement(CHANGESET_TRIGGER).click();
        return names;
    }

    /** The sandbox switch's list: "No sandbox" and each sandbox's name. */
    List<String> sandboxChoices() {
        List<String> names = openSandboxMenu().findElements(By.cssSelector("ul[role='listbox'] button")).stream().map(WebElement::getText).toList();
        driver.findElement(SANDBOX_TRIGGER).click();
        return names;
    }

    List<String> changesetActions() {
        List<String> labels = openChangesetMenu().findElements(By.cssSelector("draft-mode-actions button")).stream().map(WebElement::getText).toList();
        driver.findElement(CHANGESET_TRIGGER).click();
        return labels;
    }

    List<String> sandboxActions() {
        List<String> labels = openSandboxMenu().findElements(By.cssSelector("draft-mode-actions button")).stream().map(WebElement::getText).toList();
        driver.findElement(SANDBOX_TRIGGER).click();
        return labels;
    }

    WorkspaceSwitchPage chooseChangeset(String name) {
        return chooseChangeset(name, name);
    }

    /** Chooses a changeset by its label in the menu, and waits until the switch shows {@code working}. */
    WorkspaceSwitchPage chooseChangeset(String choice, String working) {
        openChangesetMenu().findElement(By.xpath(".//ul[@role='listbox']//button[normalize-space()='" + choice + "']")).click();
        await().until(d -> changeset().endsWith(working));
        return this;
    }

    WorkspaceSwitchPage chooseSandbox(String name) {
        openSandboxMenu().findElement(By.xpath(".//ul[@role='listbox']//button[normalize-space()='" + name + "']")).click();
        await().until(d -> sandbox().endsWith(name));
        return this;
    }

    /** Starts a changeset and waits for the tab to work in it. */
    WorkspaceSwitchPage startChangeset(String name) {
        changesetAction("New changeset");
        return createInDialog(name);
    }

    /**
     * Starts a sandbox and waits for the tab to enter it. In a changeset the dialog offers to attach it, on at first;
     * {@code showChangeset} false turns that off.
     */
    WorkspaceSwitchPage startSandbox(String name, boolean showChangeset) {
        sandboxAction("New sandbox");
        WebElement dialog = dialog();
        dialog.findElement(By.cssSelector("input")).sendKeys(name);
        if (!showChangeset) dialog.findElements(By.cssSelector("button[role='switch'][aria-checked='true']")).forEach(WebElement::click);
        dialog.findElement(By.xpath(".//button[normalize-space()='Create']")).click();
        await().until(d -> sandbox().equals("SANDBOX " + name));
        return this;
    }

    WorkspaceSwitchPage closeSandbox() {
        sandboxAction("Close sandbox");
        await().until(d -> sandbox().equals("No sandbox"));
        return this;
    }

    /** Applies the tab's changeset and returns the summary's lines; the dialog is left open on it. */
    List<String> apply() {
        changesetAction("Apply changeset…");
        dialog().findElement(By.xpath(".//button[normalize-space()='Apply']")).click();
        WebElement summary = await().until(d -> d.findElements(By.xpath("//dialog-view[.//h3[normalize-space()='Changeset applied']]")).stream().findFirst().orElse(null));
        return summary.findElements(By.cssSelector(".close-draft-outcomes li")).stream().map(WebElement::getText).toList();
    }

    String dialogTitle() {
        return dialog().findElement(By.cssSelector("h3")).getText();
    }

    /** Names and creates a new changeset from a dialog asking for one, and waits for the tab to work in it. */
    WorkspaceSwitchPage createInDialog(String name) {
        WebElement dialog = dialog();
        dialog.findElement(By.cssSelector("input")).sendKeys(name);
        dialog.findElement(By.xpath(".//button[normalize-space()='Create']")).click();
        await().until(d -> changeset().equals("CHANGESET " + name));
        return this;
    }

    String dialogText() {
        return dialog().findElement(By.cssSelector("dialog-body")).getText();
    }

    void done() {
        dialog().findElement(By.xpath(".//button[normalize-space()='Done']")).click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(DIALOG));
    }

    WorkspaceSwitchPage discard() {
        changesetAction("Discard changeset…");
        dialog().findElement(By.xpath(".//button[normalize-space()='Discard']")).click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(DIALOG));
        return this;
    }

    /** Opens the Review dialog, once the changeset menu offers it (it reads the changeset's changes as it opens). */
    WorkspaceSwitchPage openReview() {
        WebElement menu = openChangesetMenu();
        await().until(d -> !menu.findElements(By.xpath(".//button[starts-with(normalize-space(),'Review…')]")).isEmpty());
        menu.findElement(By.xpath(".//button[starts-with(normalize-space(),'Review…')]")).click();
        await().until(d -> !dialog().getText().contains("Loading…"));
        return this;
    }

    /** The Review dialog's two headings, with their counts: "Needs reconciling (n)", "Changed in live (n)". */
    List<String> reviewHeadings() {
        return dialog().findElements(By.cssSelector("h4.reconcile-heading")).stream().map(WebElement::getText).toList();
    }

    /** The Review dialog's rows, both lists, in order. */
    List<String> reviewRows() {
        return dialog().findElements(By.cssSelector(".reconcile-rows > li")).stream().map(WebElement::getText).toList();
    }

    /** Clicks a button on the first row of the Review dialog's first list. */
    WorkspaceSwitchPage resolveFirst(String label) {
        dialog().findElement(By.xpath(".//ul[@class='reconcile-rows']/li[1]//button[normalize-space()=\"" + label + "\"]")).click();
        return this;
    }

    /** Opens Apply changeset… without applying; the dialog is left open. */
    WorkspaceSwitchPage openApply() {
        changesetAction("Apply changeset…");
        dialog();
        return this;
    }

    boolean dialogButtonEnabled(String label) {
        return dialog().findElement(By.xpath(".//button[normalize-space()='" + label + "']")).isEnabled();
    }

    void cancel() {
        dialog().findElement(By.xpath(".//button[normalize-space()='Cancel']")).click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(DIALOG));
    }

    /** The bar under the header while live has done something the changeset should know about; "" when it's hidden. */
    String noticeBar() {
        return driver.findElements(By.cssSelector("draft-notice-bar")).stream().findFirst().map(WebElement::getText).orElse("");
    }

    /** Opens the current sandbox's participants, for the methods below. */
    WorkspaceSwitchPage openParticipants() {
        sandboxAction("Participants…");
        await().until(d -> !dialog().getText().contains("Loading…"));
        return this;
    }

    List<String> participants() {
        return dialog().findElements(By.cssSelector(".participants-rows .participants-row-main > span:first-child"))
                .stream().map(WebElement::getText).toList();
    }

    WorkspaceSwitchPage invite(String displayName) {
        int before = participants().size();
        WebElement dialog = dialog();
        dialog.findElement(By.xpath(".//button[contains(@class,'popover-button-trigger') and normalize-space()='Invite']")).click();
        dialog.findElement(By.xpath(".//ul[@role='listbox']//button[normalize-space()='" + displayName + "']")).click();
        await().until(d -> participants().size() == before + 1);
        return this;
    }

    WorkspaceSwitchPage remove(String displayName) {
        int before = participants().size();
        dialog().findElement(By.cssSelector("button[aria-label='Remove " + displayName + "']")).click();
        await().until(d -> participants().size() == before - 1);
        return this;
    }

    private WebElement dialog() {
        return await().until(ExpectedConditions.visibilityOfElementLocated(DIALOG));
    }

    private WebDriverWait await() {
        // A re-render can replace an element while a wait is reading it; try again rather than fail.
        var wait = new WebDriverWait(driver, Duration.ofSeconds(15));
        wait.ignoring(org.openqa.selenium.StaleElementReferenceException.class);
        return wait;
    }
}
