/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * The default UI's search canvas, driven the way a person would: its toolbar (New search, New item, and the pending
 * change's summary with Save and Discard), searches and their results, item nodes, drafts (new items), and the boxes
 * links show their own properties in.
 */
class SearchCanvasPage {

    private static final By SURFACE = By.cssSelector("search-canvas-surface");
    private static final By SUMMARY = By.cssSelector("change-summary");

    private final WebDriver driver;

    private SearchCanvasPage(WebDriver driver) {
        this.driver = driver;
    }

    /** The canvas, once the schema it needs has loaded. */
    static SearchCanvasPage of(WebDriver driver) {
        SearchCanvasPage page = new SearchCanvasPage(driver);
        page.await().until(d -> page.toolbarButton("New search").isEnabled());
        return page;
    }

    /** A new search, of this item type, run. */
    SearchNode search(String itemType) {
        int before = driver.findElements(By.cssSelector("search-node")).size();
        toolbarButton("New search").click();
        await().until(d -> d.findElements(By.cssSelector("search-node")).size() > before);
        SearchNode search = new SearchNode(driver.findElements(By.cssSelector("search-node")).getLast());
        new Select(search.element.findElement(By.cssSelector("select[aria-label='Item type']"))).selectByVisibleText(itemType);
        search.element.findElement(By.xpath(".//button[normalize-space()='Go']")).click();
        await().until(d -> search.element.getAttribute("data-ran") != null && !search.title().isEmpty() && search.title().contains("found"));
        return search;
    }

    /** A new item of this type, as a draft on the canvas. */
    Draft newItem(String itemType) {
        int before = driver.findElements(By.cssSelector("draft-node")).size();
        toolbarButton("New item").click();
        await().until(d -> d.findElements(By.cssSelector("draft-node")).size() > before);
        WebElement draft = driver.findElements(By.cssSelector("draft-node")).getLast();
        new Select(draft.findElement(By.cssSelector("select[aria-label='Item type']"))).selectByVisibleText(itemType);
        return new Draft(draft);
    }

    /** The item node showing the item with this label. */
    ItemNode item(String label) {
        return new ItemNode(await().until(d -> d.findElements(By.cssSelector("item-node")).stream()
                .filter(n -> label.equals(n.findElement(By.cssSelector("item-node-label")).getText())).findFirst().orElse(null)));
    }

    /** The labels of the items on the canvas. */
    List<String> itemLabels() {
        return driver.findElements(By.cssSelector("item-node item-node-label")).stream().map(WebElement::getText).toList();
    }

    /** The box on each line between expanded items, in the order the lines were drawn. */
    List<LinkBox> lineBoxes() {
        return driver.findElements(By.cssSelector("link-box.link-box-on-line")).stream().map(LinkBox::new).toList();
    }

    /** Whether a change is pending: the summary shows only then. */
    boolean hasPendingChange() {
        return !driver.findElements(SUMMARY).isEmpty();
    }

    /** "n changes", once the change has been checked. */
    String changeCount() {
        return summary().findElement(By.xpath("./span[contains(., 'change')]")).getText();
    }

    /**
     * What the summary says the change still needs, of items not on the canvas, and the server's problems: once the
     * server has answered with any.
     */
    List<String> summaryReasons() {
        return await().until(d -> {
            List<String> found = summary().findElements(By.cssSelector(".change-reason")).stream().map(WebElement::getText).toList();
            return found.isEmpty() ? null : found;
        });
    }

    /** Waits for the server's answer to the change as it stands, and says whether it can be saved. */
    boolean canSave(boolean expected) {
        try {
            await().until(d -> saveButton().isEnabled() == expected);
            return expected;
        } catch (org.openqa.selenium.TimeoutException e) {
            return !expected;
        }
    }

    /** Saves the change, once it's ready, and waits for it to be saved. */
    void save() {
        await().until(d -> saveButton().isEnabled());
        saveButton().click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(SUMMARY));
    }

    void discard() {
        summary().findElement(By.xpath(".//button[normalize-space()='Discard']")).click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(SUMMARY));
    }

    private WebElement summary() {
        return await().until(ExpectedConditions.visibilityOfElementLocated(SUMMARY));
    }

    private WebElement saveButton() {
        return summary().findElement(By.xpath(".//button[normalize-space()='Save' or normalize-space()='Saving…']"));
    }

    private WebElement toolbarButton(String label) {
        return driver.findElement(By.xpath("//search-canvas-toolbar//button[normalize-space()='" + label + "']"));
    }

    /** While a link is being made: the press on a lit node that finishes it. */
    private void pressToFinishLink(WebElement target) {
        await().until(d -> target.getAttribute("data-target") != null);
        target.click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector(".search-canvas-linking")));
    }

    private static void typeInto(WebElement field, String value) {
        field.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        if (!value.isEmpty()) {
            field.sendKeys(value);
        }
    }

    private WebDriverWait await() {
        return new WebDriverWait(driver, Duration.ofSeconds(15));
    }

    /** A search and its results. */
    final class SearchNode {

        private final WebElement element;

        private SearchNode(WebElement element) {
            this.element = element;
        }

        String title() {
            return element.findElement(By.cssSelector("canvas-node-header > span")).getText();
        }

        /**
         * Drags the result with this title out onto empty canvas, (x, y) from the canvas's top-left, where it becomes an
         * item node. Chrome's native drag and drop can't be driven through WebDriver, so the drag's events are dispatched
         * from the page, through the canvas's own handlers; what the browser would check itself (that the canvas accepts
         * the drop there, with an effect the drag allows) is checked here instead.
         */
        ItemNode pullOut(String title, int x, int y) {
            WebElement tile = element.findElement(By.xpath(".//result-tile[.//result-tile-title[normalize-space()='" + title + "']]"));
            Object refused = ((JavascriptExecutor) driver).executeScript("""
                    const [tile, surface, x, y] = arguments;
                    const box = surface.getBoundingClientRect();
                    const at = { clientX: box.left + x, clientY: box.top + y };
                    const target = document.elementFromPoint(at.clientX, at.clientY);
                    const data = new DataTransfer();
                    const drag = (type, on, more = {}) => {
                      const event = new DragEvent(type, { bubbles: true, cancelable: true, dataTransfer: data, ...more });
                      on.dispatchEvent(event);
                      return event;
                    };
                    drag('dragstart', tile);
                    const over = drag('dragover', target, at);
                    const allowed = data.effectAllowed;
                    const accepted = over.defaultPrevented && (allowed === 'all' || allowed.toLowerCase().includes(data.dropEffect));
                    if (accepted) drag('drop', target, at);
                    drag('dragend', tile);
                    return accepted ? null : `not accepted: drop effect ${data.dropEffect}, drag allows ${allowed}`;
                    """, tile, driver.findElement(SURFACE), x, y);
            if (refused != null) {
                throw new AssertionError("Dropping " + title + " on the canvas was " + refused);
            }
            return item(title);
        }

        void close() {
            element.findElement(By.cssSelector("button[aria-label='Close search']")).click();
        }
    }

    /** An item node. */
    final class ItemNode {

        private final WebElement element;

        private ItemNode(WebElement element) {
            this.element = element;
        }

        /** Moves it by (dx, dy), dragging it by its title bar. */
        ItemNode moveBy(int dx, int dy) {
            new Actions(driver).clickAndHold(element.findElement(By.cssSelector("canvas-node-header > span"))).moveByOffset(dx / 2, dy / 2)
                    .moveByOffset(dx - dx / 2, dy - dy / 2).release().perform();
            return this;
        }

        /** Turns edit mode on (✎). */
        ItemNode edit() {
            button("Edit").click();
            await().until(d -> !element.findElements(By.cssSelector("item-node-fields")).isEmpty());
            return this;
        }

        ItemNode doneEditing() {
            button("Done editing").click();
            return this;
        }

        /** In edit mode: a property's field, typed over. */
        ItemNode setField(String property, String value) {
            typeInto(element.findElement(By.cssSelector("item-node-fields input[aria-label='" + property + "']")), value);
            return this;
        }

        /** In edit mode: whether this property's field is marked as changed. */
        boolean isChanged(String property) {
            return element.findElement(By.xpath(".//item-node-fields/change-field[.//input[@aria-label='" + property + "']]"))
                    .getAttribute("data-changed") != null;
        }

        /** What it shows of a property (not in edit mode). */
        String shown(String property) {
            return element.findElement(By.xpath(".//result-rows/result-row[span[@class='result-row-name'][normalize-space()='"
                    + property + "']]/span[@class='result-row-value']")).getText();
        }

        /** In edit mode: starts a link through `link` ("Link {link}"), then finishes it on this item node or draft. */
        ItemNode link(String link, Object target) {
            element.findElement(By.xpath(".//item-node-fields//button[normalize-space()='Link " + link + "']")).click();
            pressToFinishLink(target instanceof ItemNode n ? n.element : ((Draft) target).element);
            return this;
        }

        ItemNode delete() {
            button("Delete this item").click();
            await().until(d -> isDeleted());
            return this;
        }

        ItemNode keep() {
            button("Keep this item").click();
            await().until(d -> !isDeleted());
            return this;
        }

        boolean isDeleted() {
            return element.getAttribute("data-deleted") != null;
        }

        boolean isPending() {
            return element.getAttribute("data-pending") != null;
        }

        ItemNode expand() {
            button("Expand linked items").click();
            return this;
        }

        /** The labels of the items it shows nested through this link. */
        List<String> linked(String link) {
            return element.findElements(By.xpath(".//result-tile-link[span[normalize-space()='" + link + "']]//linked-tile")).stream()
                    .map(t -> t.findElement(By.cssSelector(".linked-tile-label")).getText()).toList();
        }

        /** The box of its link to the nested item with this label. */
        LinkBox linkTo(String label) {
            return new LinkBox(element.findElement(By.xpath(".//linked-link[.//*[contains(@class,'linked-tile-label')][normalize-space()='"
                    + label + "']]/link-box")));
        }

        /** What the pending change needs of it, as it says under its label. */
        List<String> reasons() {
            return await().until(d -> {
                List<String> found = element.findElements(By.cssSelector("item-node-body > .change-reason")).stream().map(WebElement::getText).toList();
                return found.isEmpty() ? null : found;
            });
        }

        /** The ways out the server offers it, as buttons. */
        List<String> ways() {
            return element.findElements(By.cssSelector("item-node-ways button")).stream().map(WebElement::getText).toList();
        }

        ItemNode chooseWay(String label) {
            element.findElement(By.xpath(".//item-node-ways//button[normalize-space()='" + label + "']")).click();
            return this;
        }

        private WebElement button(String label) {
            return element.findElement(By.cssSelector("canvas-node-buttons button[aria-label='" + label + "']"));
        }
    }

    /** A new item, not yet saved. */
    final class Draft {

        private final WebElement element;

        private Draft(WebElement element) {
            this.element = element;
        }

        Draft setField(String property, String value) {
            typeInto(element.findElement(By.cssSelector("draft-node-body input[aria-label='" + property + "']")), value);
            return this;
        }

        /** Starts a link through `link` ("Link {link}"), then finishes it on this item node or draft. */
        Draft link(String link, Object target) {
            element.findElement(By.xpath(".//button[normalize-space()='Link " + link + "']")).click();
            pressToFinishLink(target instanceof ItemNode n ? n.element : ((Draft) target).element);
            return this;
        }

        /** Chooses a file for a binary link; it's uploaded when the change is saved. */
        Draft chooseFile(String binaryLink, Path file) {
            element.findElement(By.cssSelector("input[aria-label='Choose a file for " + binaryLink + "']")).sendKeys(file.toAbsolutePath().toString());
            await().until(d -> !element.findElements(By.cssSelector("binary-slot-file")).isEmpty());
            return this;
        }

        /** What the pending change needs of it, beside the fields and links it's about. */
        List<String> reasons() {
            return element.findElements(By.cssSelector(".change-reason")).stream().map(WebElement::getText).toList();
        }
    }

    /** A link's own box: its properties, and in edit mode their fields and ✕ to remove it (↺ once removed). */
    final class LinkBox {

        private final WebElement element;

        private LinkBox(WebElement element) {
            this.element = element;
        }

        /** Reading: the value shown of a property. */
        String value(String property) {
            return element.findElement(By.xpath(".//link-box-row[span[normalize-space()='" + property + "']]/span[@class='link-box-value']")).getText();
        }

        /** Editing: a property's field, typed over. */
        LinkBox setField(String property, String value) {
            typeInto(element.findElement(By.cssSelector("input[aria-label='" + property + "']")), value);
            return this;
        }

        LinkBox remove() {
            element.findElement(By.cssSelector("button[aria-label^='Remove this']")).click();
            return this;
        }

        boolean isRemoved() {
            return element.getAttribute("data-removed") != null;
        }
    }
}
