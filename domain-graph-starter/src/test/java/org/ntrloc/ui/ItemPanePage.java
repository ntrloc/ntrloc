/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * One item pane in the admin UI's Search view: its tabs, its read-only and edit-mode property
 * groups, and its Edit/Save/Cancel/Delete actions. Holds on to the pane element itself, so it keeps
 * working after an edit changes the pane's title.
 *
 * Text is read with textContent rather than getText(): the pane styles some text (e.g. its title)
 * with CSS case transforms, and getText() returns the rendered form.
 */
class ItemPanePage {

    private static final By TITLE = By.cssSelector(".pane-view-title");
    private static final By EDIT = By.cssSelector("item-pane-actions button[title='Edit']");
    private static final By SAVE = By.cssSelector("item-pane-actions button[title='Save']");
    /** What a binary link holds (or "None"), and while editing what's added to it; not the row to attach more from. */
    private static final By HELD = By.cssSelector(".item-pane-link-target:not(.item-pane-binary-attach)");
    private static final By SAVE_ERRORS = By.cssSelector(".item-pane-save-errors > div");

    private final WebDriver driver;
    private final WebElement pane;

    private ItemPanePage(WebDriver driver, WebElement pane) {
        this.driver = driver;
        this.pane = pane;
    }

    /** Waits for an item pane with this title to appear, and returns it. */
    static ItemPanePage titled(WebDriver driver, String title) {
        By pane = By.xpath("//pane-view[.//span[contains(@class,'pane-view-title')][.='" + title + "']]");
        return new ItemPanePage(driver, new WebDriverWait(driver, Duration.ofSeconds(15))
                .until(ExpectedConditions.presenceOfElementLocated(pane)));
    }

    /** Waits until the item has loaded (or failed to), so its content can be read. */
    ItemPanePage awaitLoaded() {
        await().until(d -> !text(pane.findElement(By.cssSelector("item-pane-view"))).equals("Loading…"));
        return this;
    }

    String title() {
        return text(pane.findElement(TITLE));
    }

    /** The pane's whole content text, e.g. "Item not found." for a pane with no item to show. */
    String contentText() {
        return text(pane.findElement(By.cssSelector("item-pane-view")));
    }

    boolean isOpen() {
        try {
            pane.isDisplayed();
            return true;
        } catch (StaleElementReferenceException e) {
            return false;
        }
    }

    void close() {
        pane.findElement(By.cssSelector("pane-view-header button[title='Close']")).click();
        awaitClosed();
    }

    void awaitClosed() {
        await().until(ExpectedConditions.stalenessOf(pane));
    }

    List<String> tabs() {
        return pane.findElements(By.cssSelector("tab-view-tabs button[role='tab']")).stream().map(ItemPanePage::text).toList();
    }

    ItemPanePage openTab(String label) {
        WebElement tab = pane.findElement(By.xpath(".//tab-view-tabs/button[@role='tab'][.='" + label + "']"));
        tab.click();
        await().until(d -> "true".equals(tab.getDomAttribute("aria-selected")));
        return this;
    }

    /** The active tab's panel text, e.g. "No links." */
    String tabText() {
        return text(pane.findElement(By.cssSelector("tab-view-panel")));
    }

    /** The Categories tab's list of the item's categories (or that it has none), without its actions. */
    String categories() {
        return text(pane.findElement(By.cssSelector(".item-pane-category-list")));
    }

    /** The States tab's rows, state machine name to current state, in order. */
    Map<String, String> states() {
        Map<String, String> states = new LinkedHashMap<>();
        for (WebElement row : pane.findElements(By.cssSelector(".item-pane-state"))) {
            states.put(text(row.findElement(By.cssSelector(".item-pane-state-machine"))), text(row.findElement(By.cssSelector(".item-pane-state-value"))));
        }
        return states;
    }

    /** The group headers shown on the Properties tab, in order (the root group has none). */
    List<String> groupPaths() {
        return pane.findElements(By.cssSelector(".item-pane-property-group-path")).stream().map(ItemPanePage::text).toList();
    }

    /** groupPath is null for the root group. */
    List<String> propertyNames(String groupPath) {
        return group(groupPath).findElements(By.cssSelector("input-control > .input-control-name")).stream().map(ItemPanePage::text).toList();
    }

    /** A property's displayed value on the read-only Properties tab. groupPath is null for the root group. */
    String value(String groupPath, String name) {
        return text(leaf(groupPath, name).findElement(By.cssSelector(".input-control-value")));
    }

    boolean canEdit() {
        return !pane.findElements(EDIT).isEmpty();
    }

    boolean canDelete() {
        return !pane.findElements(By.cssSelector("item-pane-actions button[title='Delete']")).isEmpty();
    }

    /** Why the item can't be changed here (e.g. in a sandbox), or "" when it can. */
    String readOnlyNote() {
        return pane.findElements(By.cssSelector(".item-pane-read-only")).stream().map(ItemPanePage::text).findFirst().orElse("");
    }

    /** On the Categories tab: whether it offers to recalculate the item's categories (admins, in live). */
    boolean canRecalculateCategories() {
        return !pane.findElements(By.cssSelector(".item-pane-categories-recalculate button")).isEmpty();
    }

    boolean isEditing() {
        return !pane.findElements(SAVE).isEmpty();
    }

    ItemPanePage edit() {
        pane.findElement(EDIT).click();
        await().until(d -> isEditing());
        return this;
    }

    /** Replaces the text in a text or number field. */
    ItemPanePage type(String groupPath, String name, String value) {
        WebElement field = leaf(groupPath, name).findElement(By.cssSelector("input.input-control-field"));
        field.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        if (!value.isEmpty()) {
            field.sendKeys(value);
        }
        return this;
    }

    ItemPanePage toggle(String groupPath, String name) {
        leaf(groupPath, name).findElement(By.cssSelector("input[type='checkbox']")).click();
        return this;
    }

    /** Picks one value from a single-valued controlled-list property's picker, by its label. */
    ItemPanePage pick(String name, String label) {
        WebElement leaf = leaf(null, name);
        leaf.findElement(By.cssSelector(".popover-button-trigger")).click();
        leaf.findElement(By.xpath(".//ul[@role='listbox']//button[.='" + label + "']")).click();
        return this;
    }

    /** Checks or unchecks values in a multi-valued controlled-list property's picker, by their labels. */
    ItemPanePage toggleChoices(String name, String... labels) {
        WebElement leaf = leaf(null, name);
        WebElement trigger = leaf.findElement(By.cssSelector(".popover-button-trigger"));
        await().until(d -> trigger.isEnabled());
        trigger.click();
        for (String label : labels) {
            leaf.findElement(By.xpath(".//ul[@role='listbox']//label[normalize-space()='" + label + "']/input")).click();
        }
        trigger.click();
        return this;
    }

    /** Saves, and waits for the pane to leave edit mode and show the reloaded item. */
    ItemPanePage save() {
        pane.findElement(SAVE).click();
        await().until(d -> !isEditing() && canEdit());
        return this;
    }

    /** Saves a change the server rejects, and returns the error messages the pane shows. */
    List<String> saveExpectingErrors() {
        pane.findElement(SAVE).click();
        await().until(d -> !pane.findElements(SAVE_ERRORS).isEmpty());
        return pane.findElements(SAVE_ERRORS).stream().map(ItemPanePage::text).toList();
    }

    ItemPanePage cancel() {
        pane.findElement(By.cssSelector("item-pane-actions button[title='Cancel']")).click();
        await().until(d -> !isEditing());
        return this;
    }

    /** Clicks Delete, then OK (confirm) or Cancel in the confirmation popup. */
    void delete(boolean confirm) {
        pane.findElement(By.cssSelector("item-pane-actions button[title='Delete']")).click();
        WebElement dialog = await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("modal-popup-view")));
        dialog.findElement(By.xpath(".//button[normalize-space()='" + (confirm ? "OK" : "Cancel") + "']")).click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector("modal-popup-view")));
    }

    /** The Binaries tab's binary links, by name, in order. */
    List<String> binaryLinks() {
        return pane.findElements(By.cssSelector("[data-binary-link]")).stream().map(link -> link.getDomAttribute("data-binary-link")).toList();
    }

    /**
     * What a binary link holds, each as its summary ("image/png · 1.2 KB", or a file waiting to be uploaded: its name), or
     * "None".
     */
    List<String> heldThrough(String binaryLink) {
        return binaryLink(binaryLink).findElements(HELD).stream()
                .map(target -> target.findElements(By.cssSelector(".item-pane-link-target-label, .item-pane-binary-summary .item-pane-binary-detail"))
                        .stream().findFirst().map(ItemPanePage::text).orElse(text(target)))
                .toList();
    }

    /** The link properties of the binary held at this position, name to value, as read when not editing. */
    Map<String, String> linkProperties(String binaryLink, int position) {
        Map<String, String> properties = new LinkedHashMap<>();
        held(binaryLink, position).findElements(By.cssSelector("[data-link-properties] .item-pane-property")).forEach(row -> properties.put(
                text(row.findElement(By.className("item-pane-property-name"))), text(row.findElement(By.className("item-pane-property-value")))));
        return properties;
    }

    ItemPanePage toggleDetach(String binaryLink, int position) {
        held(binaryLink, position).findElement(By.cssSelector(
                "button[aria-label='Detach this binary'], button[aria-label='Keep this binary']")).click();
        return this;
    }

    boolean markedForDetach(String binaryLink, int position) {
        return held(binaryLink, position).getDomAttribute("data-removed") != null;
    }

    /** Replaces a link property's value for the binary at this position (held, then added), while editing. */
    ItemPanePage typeLinkProperty(String binaryLink, int position, String name, String value) {
        WebElement field = held(binaryLink, position)
                .findElement(By.xpath(".//input-control[span[@class='input-control-name'][.='" + name + "']]//input"));
        field.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        field.sendKeys(value);
        return this;
    }

    /** The stored binaries offered to attach through a binary link, as their summaries, closing the list again. */
    List<String> storedBinariesOffered(String binaryLink) {
        WebElement picker = openStoredBinaryPicker(binaryLink);
        List<String> offered = picker.findElements(By.cssSelector(".item-pane-binary-picker-option")).stream().map(ItemPanePage::text).toList();
        picker.findElement(By.xpath("./button")).click();
        return offered;
    }

    /** Picks the stored binary offered at this position to attach through a binary link. */
    ItemPanePage chooseStoredBinary(String binaryLink, int position) {
        openStoredBinaryPicker(binaryLink).findElements(By.cssSelector(".item-pane-binary-picker-option")).get(position).click();
        return this;
    }

    /** Chooses a file to attach through a binary link; it's uploaded when the item is saved. */
    ItemPanePage attachFile(String binaryLink, java.nio.file.Path file) {
        binaryLink(binaryLink).findElement(By.cssSelector("input[type='file']")).sendKeys(file.toAbsolutePath().toString());
        return this;
    }

    boolean canAttach(String binaryLink) {
        return !binaryLink(binaryLink).findElements(By.cssSelector("input[type='file']")).isEmpty();
    }

    private WebElement openStoredBinaryPicker(String binaryLink) {
        WebElement picker = binaryLink(binaryLink).findElement(By.xpath(".//popover-button[button[normalize-space()='Choose a stored binary']]"));
        picker.findElement(By.xpath("./button")).click();
        await().until(d -> picker.findElements(By.xpath(".//*[.='Loading…']")).isEmpty()
                && !picker.findElements(By.cssSelector(".item-pane-binary-picker")).isEmpty());
        return picker;
    }

    private WebElement binaryLink(String name) {
        return pane.findElement(By.cssSelector("[data-binary-link='" + name + "']"));
    }

    private WebElement held(String binaryLink, int position) {
        return binaryLink(binaryLink).findElements(HELD).get(position);
    }

    private WebElement group(String groupPath) {
        String isGroup = "contains(concat(' ', normalize-space(@class), ' '), ' item-pane-property-group ')";
        String pathHeader = "div[contains(concat(' ', normalize-space(@class), ' '), ' item-pane-property-group-path ')]";
        return pane.findElement(By.xpath(groupPath == null
                ? ".//div[" + isGroup + "][not(" + pathHeader + ")]"
                : ".//div[" + isGroup + "][" + pathHeader + "[.='" + groupPath + "']]"));
    }

    private WebElement leaf(String groupPath, String name) {
        return group(groupPath).findElement(By.xpath(".//input-control[span[@class='input-control-name'][.='" + name + "']]"));
    }

    private static String text(WebElement element) {
        return element.getDomProperty("textContent").trim();
    }

    private WebDriverWait await() {
        return new WebDriverWait(driver, Duration.ofSeconds(15));
    }
}
