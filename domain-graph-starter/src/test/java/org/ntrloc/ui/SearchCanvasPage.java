/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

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

    /** What the binary shown over the canvas is said to be ("Preview of {item} · {binary link}"), and whether it's a picture. */
    String previewTitle() {
        return driver.findElement(By.cssSelector("preview-panel")).getAttribute("aria-label");
    }

    boolean previewShowsPicture() {
        return !driver.findElements(By.cssSelector("preview-body img")).isEmpty();
    }

    /** "Show on canvas", from the binary shown over the canvas: it becomes a binary node. */
    BinaryNode showPreviewOnCanvas() {
        int before = driver.findElements(By.cssSelector("binary-node")).size();
        driver.findElement(By.xpath("//preview-header//button[normalize-space()='Show on canvas']")).click();
        await().until(d -> d.findElements(By.cssSelector("binary-node")).size() > before);
        return new BinaryNode(driver.findElements(By.cssSelector("binary-node")).getLast());
    }

    /** The binary nodes on the canvas. */
    List<BinaryNode> binaryNodes() {
        return driver.findElements(By.cssSelector("binary-node")).stream().map(BinaryNode::new).toList();
    }

    /** The labels on the lines between nodes. */
    List<String> lineLabels() {
        return driver.findElements(By.cssSelector("svg.link-lines text")).stream().map(WebElement::getText).filter(t -> !t.isEmpty()).toList();
    }

    /** Escape: the binary shown over the canvas goes. */
    void closePreview() {
        driver.findElement(By.tagName("body")).sendKeys(Keys.ESCAPE);
        await().until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector("preview-overlay")));
    }

    /** What the header's user menu button says: the signed-in user's display name (or email), or "Acting as {name}". */
    String userMenuSummary() {
        return driver.findElement(By.cssSelector("user-menu .popover-button-trigger")).getText().replace('\n', ' ').trim();
    }

    /** The users the open user menu offers to act as, as "{name} {email}"; empty when it offers none (not an admin). */
    List<String> actableUsers() {
        WebElement panel = openUserMenu();
        List<String> users = panel.findElements(By.cssSelector("user-menu-act-as li button")).stream()
                .map(b -> b.getText().replace('\n', ' ').trim()).toList();
        closeUserMenu();
        return users;
    }

    /** Acts as the user with this name, through the user menu, waiting for the canvas to read as them. */
    void actAs(String displayName) {
        WebElement panel = openUserMenu();
        await().until(d -> !panel.findElements(By.xpath(".//user-menu-act-as//button[starts-with(normalize-space(), '" + displayName + "')]")).isEmpty());
        panel.findElement(By.xpath(".//user-menu-act-as//button[starts-with(normalize-space(), '" + displayName + "')]")).click();
        await().until(d -> userMenuSummary().equals("Acting as " + displayName));
    }

    /** Stops acting as someone, through the user menu. */
    void stopActing() {
        openUserMenu().findElement(By.xpath(".//button[starts-with(normalize-space(), 'Stop acting as')]")).click();
        await().until(d -> !userMenuSummary().startsWith("Acting as"));
    }

    /** Whether the user menu lets who the tab acts as change now (it says why not when it doesn't). */
    boolean actingChangeable() {
        WebElement panel = openUserMenu();
        boolean changeable = panel.findElements(By.cssSelector(".user-menu-note")).isEmpty();
        closeUserMenu();
        return changeable;
    }

    /** Sign out, from the user menu. */
    void signOut() {
        openUserMenu().findElement(By.cssSelector("button.layout-sign-out")).click();
    }

    /** The item types a new search offers (the new search is closed again). */
    List<String> searchableTypes() {
        int before = driver.findElements(By.cssSelector("search-node")).size();
        toolbarButton("New search").click();
        await().until(d -> d.findElements(By.cssSelector("search-node")).size() > before);
        WebElement search = driver.findElements(By.cssSelector("search-node")).getLast();
        List<String> types = new Select(search.findElement(By.cssSelector("select[aria-label='Item type']"))).getOptions().stream()
                .map(WebElement::getText).toList();
        search.findElement(By.cssSelector("button[aria-label='Close search']")).click();
        return types;
    }

    private WebElement openUserMenu() {
        if (driver.findElements(By.cssSelector("user-menu-panel")).isEmpty()) {
            driver.findElement(By.cssSelector("user-menu .popover-button-trigger")).click();
        }
        return await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("user-menu-panel")));
    }

    private void closeUserMenu() {
        driver.findElement(By.cssSelector("user-menu .popover-button-trigger")).click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector("user-menu-panel")));
    }

    /** Chooses where the tab works, by the header's option for it ("Live", "Sandbox: {name}"), waiting for the canvas to follow. */
    void chooseWorkspace(String label) {
        new Select(driver.findElement(By.cssSelector("select[aria-label='Workspace']"))).selectByVisibleText(label);
        await().until(d -> label.equals("Live") == d.findElements(By.cssSelector("search-canvas-band")).isEmpty());
        await().until(d -> d.findElements(By.cssSelector("item-node[data-loading]")).isEmpty());
    }

    /** Whether where the tab works can be changed now. */
    boolean workspaceChangeable() {
        return driver.findElement(By.cssSelector("select[aria-label='Workspace']")).isEnabled();
    }

    /** What the canvas says of working in a sandbox; null in live. */
    String sandboxBand() {
        List<WebElement> band = driver.findElements(By.cssSelector("search-canvas-band"));
        return band.isEmpty() ? null : band.getFirst().getText();
    }

    boolean offersNewItem() {
        return !driver.findElements(By.xpath("//search-canvas-toolbar//button[normalize-space()='New item']")).isEmpty();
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

    /** Saves the change, once it's ready, and waits for it to be saved and for the items it touched to load again. */
    void save() {
        await().until(d -> saveButton().isEnabled());
        saveButton().click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(SUMMARY));
        await().until(d -> d.findElements(By.cssSelector("item-node[data-loading]")).isEmpty());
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

    /**
     * Drags an element out onto empty canvas, (x, y) from the canvas's top-left. Chrome's native drag and drop can't be
     * driven through WebDriver, so the drag's events are dispatched from the page, through the canvas's own handlers;
     * what the browser would check itself (that the canvas accepts the drop there, with an effect the drag allows) is
     * checked here instead. what: what's dragged, for a failure's message.
     */
    private void dragOntoCanvas(WebElement dragged, int x, int y, String what) {
        Object refused = ((JavascriptExecutor) driver).executeScript("""
                const [dragged, surface, x, y] = arguments;
                const box = surface.getBoundingClientRect();
                const at = { clientX: box.left + x, clientY: box.top + y };
                const target = document.elementFromPoint(at.clientX, at.clientY);
                const data = new DataTransfer();
                const drag = (type, on, more = {}) => {
                  const event = new DragEvent(type, { bubbles: true, cancelable: true, dataTransfer: data, ...more });
                  on.dispatchEvent(event);
                  return event;
                };
                // Grabbed at its top-left corner, as a pointer would be somewhere: the node lands with that corner at (x, y).
                const grabbed = dragged.getBoundingClientRect();
                drag('dragstart', dragged, { clientX: grabbed.left, clientY: grabbed.top });
                const over = drag('dragover', target, at);
                const allowed = data.effectAllowed;
                const accepted = over.defaultPrevented && (allowed === 'all' || allowed.toLowerCase().includes(data.dropEffect));
                if (accepted) drag('drop', target, at);
                drag('dragend', dragged);
                return accepted ? null : `not accepted: drop effect ${data.dropEffect}, drag allows ${allowed}`;
                """, dragged, driver.findElement(SURFACE), x, y);
        if (refused != null) {
            throw new AssertionError("Dropping " + what + " on the canvas was " + refused);
        }
    }

    /** In a multi-valued field (multi-field, by path): "+ Add value", then the new value typed in. */
    private void addValue(WebElement within, String path, String value) {
        WebElement field = within.findElement(By.cssSelector("multi-field[aria-label='" + path + "']"));
        int before = field.findElements(By.cssSelector("multi-field-value")).size();
        field.findElement(By.xpath(".//button[normalize-space()='Add value']")).click();
        typeInto(await().until(d -> field.findElement(By.cssSelector("input[aria-label='" + path + " " + (before + 1) + "']"))), value);
    }

    /** In a multi-valued field: ✕ on its nth value (from 1). */
    private static void removeValue(WebElement within, String path, int n) {
        within.findElement(By.cssSelector("button[aria-label='Remove " + path + " " + n + "']")).click();
    }

    /** In a multi-valued field with a list of values: ticks or unticks the one with this label. */
    private static void toggleValue(WebElement within, String path, String label) {
        within.findElement(By.xpath(".//multi-field[@aria-label='" + path + "']//label[normalize-space()='" + label + "']/input")).click();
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

        /** Drags the result with this title out onto empty canvas (dragOntoCanvas), where it becomes an item node. */
        ItemNode pullOut(String title, int x, int y) {
            WebElement tile = element.findElement(By.xpath(".//result-tile[.//result-tile-title[normalize-space()='" + title + "']]"));
            dragOntoCanvas(tile, x, y, title);
            return item(title);
        }

        void close() {
            element.findElement(By.cssSelector("button[aria-label='Close search']")).click();
        }

        /** Adds a criterion: the property as its list says it ("dimensions › height"), "is", and a value typed in. */
        SearchNode where(String property, String value) {
            int before = element.findElements(By.cssSelector("criterion-row")).size();
            element.findElement(By.xpath(".//button[normalize-space()='Add criteria']")).click();
            await().until(d -> element.findElements(By.cssSelector("criterion-row")).size() > before);
            WebElement row = element.findElements(By.cssSelector("criterion-row")).getLast();
            new Select(row.findElement(By.cssSelector("select[aria-label='Property']"))).selectByVisibleText(property);
            typeInto(row.findElement(By.cssSelector("input[aria-label='Value']")), value);
            return this;
        }

        /** Runs the search again with its criteria, waiting for the results to be theirs. */
        SearchNode go() {
            element.findElement(By.xpath(".//button[normalize-space()='Go']")).click();
            await().until(d -> element.findElements(By.cssSelector("search-node-results[data-stale]")).isEmpty()
                    && element.findElement(By.cssSelector(".search-node-go")).isEnabled());
            return this;
        }

        /** What the result with this title shows of its states ("machine: state" each) and its categories (null: not shown). */
        List<String> resultStates(String title) {
            return result(title).findElements(By.cssSelector("item-facts[aria-label='states'] result-row")).stream()
                    .map(row -> row.findElement(By.cssSelector(".result-row-name")).getText() + ": "
                            + row.findElement(By.cssSelector(".result-row-value")).getText()).toList();
        }

        String resultCategories(String title) {
            List<WebElement> shown = result(title).findElements(By.cssSelector("item-facts[aria-label='categories'] .item-facts-value"));
            return shown.isEmpty() ? null : shown.getFirst().getText();
        }

        /** Ticks or unticks a box in the results' Display menu, by its label, then closes the menu. */
        SearchNode toggleDisplay(String label) {
            WebElement button = element.findElement(By.xpath(".//search-node-toolbar//button[normalize-space()='Display']"));
            button.click();
            WebElement panel = await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("display-menu-panel")));
            panel.findElement(By.xpath(".//label[normalize-space()='" + label + "']/input")).click();
            button.click();
            await().until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector("display-menu-panel")));
            return this;
        }

        private WebElement result(String title) {
            return element.findElement(By.xpath(".//result-tile[.//result-tile-title[normalize-space()='" + title + "']]"));
        }

        List<String> resultTitles() {
            return element.findElements(By.cssSelector("result-tile-title")).stream().map(WebElement::getText).toList();
        }

        /** The sort choices offered, as they read ("sort by dimensions › height"). */
        List<String> sortChoices() {
            return element.findElements(By.cssSelector("select[aria-label='Sort by'] option")).stream().map(WebElement::getText).toList();
        }
    }

    /** An item node. */
    final class ItemNode {

        private final WebElement element;

        private ItemNode(WebElement element) {
            this.element = element;
        }

        /** Whether it offers to be edited (✎) and to be deleted. */
        boolean offersEdit() {
            return !element.findElements(By.cssSelector("canvas-node-buttons button[aria-label='Edit']")).isEmpty();
        }

        boolean offersDelete() {
            return !element.findElements(By.cssSelector("canvas-node-buttons button[aria-label='Delete this item']")).isEmpty();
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
            return element.findElement(By.xpath(".//item-node-fields//change-field[.//*[@aria-label='" + property + "']]"))
                    .getAttribute("data-changed") != null;
        }

        /** What it shows of a property, by path ("dimensions.height": under its group's name), not in edit mode. */
        String shown(String path) {
            StringBuilder xpath = new StringBuilder(".//item-node-body/result-rows");
            String[] names = path.split("\\.");
            for (int i = 0; i < names.length - 1; i++) {
                xpath.append("/result-group[span[@class='result-group-name'][normalize-space()='").append(names[i]).append("']]/result-rows");
            }
            xpath.append("/result-row[span[@class='result-row-name'][normalize-space()='").append(names[names.length - 1])
                    .append("']]/span[@class='result-row-value']");
            return element.findElement(By.xpath(xpath.toString())).getText();
        }

        /** Whether it shows anything of a property group. */
        boolean showsGroup(String group) {
            return !element.findElements(By.xpath(".//result-group[span[@class='result-group-name'][normalize-space()='" + group + "']]")).isEmpty();
        }

        /** Ticks or unticks a box in its Display menu, by its label, then closes the menu. */
        ItemNode toggleDisplay(String label) {
            WebElement button = element.findElement(By.xpath(".//button[normalize-space()='Display']"));
            button.click();
            WebElement panel = await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("display-menu-panel")));
            panel.findElement(By.xpath(".//label[normalize-space()='" + label + "']/input")).click();
            button.click();
            await().until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector("display-menu-panel")));
            return this;
        }

        /** The state it's in per state machine, as shown ("—" for one it hasn't entered); empty when not shown. */
        Map<String, String> states() {
            Map<String, String> states = new java.util.LinkedHashMap<>();
            element.findElements(By.cssSelector("item-facts[aria-label='states'] result-row")).forEach(row -> states.put(
                    row.findElement(By.cssSelector(".result-row-name")).getText(), row.findElement(By.cssSelector(".result-row-value")).getText()));
            return states;
        }

        /** Its categories as shown ("none" for none); null when not shown. */
        String categories() {
            List<WebElement> shown = element.findElements(By.cssSelector("item-facts[aria-label='categories'] .item-facts-value"));
            return shown.isEmpty() ? null : shown.getFirst().getText();
        }

        /** An admin's "Recalculate categories", and what it says of the outcome. */
        String recalculateCategories() {
            element.findElement(By.xpath(".//item-facts//button[normalize-space()='Recalculate categories']")).click();
            return await().until(d -> {
                List<WebElement> note = element.findElements(By.cssSelector(".item-facts-note"));
                return note.isEmpty() || note.getFirst().getText().isEmpty() ? null : note.getFirst().getText();
            });
        }

        /** What it says of being behind its type, line by line; empty when it isn't. */
        List<String> lagging() {
            return element.findElements(By.cssSelector("item-lagging p, item-lagging li")).stream().map(WebElement::getText).toList();
        }

        /** In edit mode, for an item behind its type: the revisions an edit can aim at, as they read. */
        List<String> revisionChoices() {
            List<WebElement> select = element.findElements(By.cssSelector("select[aria-label='Revision to edit towards']"));
            return select.isEmpty() ? List.of() : new Select(select.getFirst()).getOptions().stream().map(WebElement::getText).toList();
        }

        /** In edit mode: aims the edit at the revision with this label, whose definitions the fields take. */
        ItemNode editTowards(String label) {
            new Select(element.findElement(By.cssSelector("select[aria-label='Revision to edit towards']"))).selectByVisibleText(label);
            return this;
        }

        /** In edit mode: whether a property has a field. */
        boolean hasField(String path) {
            return !element.findElements(By.cssSelector("item-node-fields input[aria-label='" + path + "']")).isEmpty();
        }

        /** Whether it shows a section for this binary link (reading: only when it holds something). */
        boolean showsBinaryLink(String link) {
            return !element.findElements(binarySection(link)).isEmpty();
        }

        /** Whether this binary link's section is folded (as it is once what it holds is out on the canvas). */
        boolean binaryLinkFolded(String link) {
            return element.findElement(binarySection(link)).getAttribute("data-folded") != null;
        }

        /** How many binaries it holds through this binary link, as shown (detached ones still shown until saved). */
        int heldCount(String link) {
            return element.findElements(By.cssSelector("binary-section[aria-label='" + link + "'] binary-held:not([data-pending])")).size();
        }

        /** The box of the nth binary (from 1) it holds through this binary link. */
        LinkBox heldBox(String link, int n) {
            return new LinkBox(element.findElement(By.cssSelector("binary-section[aria-label='" + link + "'] binary-held:nth-of-type(" + n
                    + ") > link-box")));
        }

        /** In edit mode: whether this binary link offers to attach more. */
        boolean canAttach(String link) {
            return !element.findElement(binarySection(link)).findElements(By.xpath(".//button[normalize-space()='Choose file…']")).isEmpty();
        }

        /** In edit mode: a file chosen to attach through this binary link (uploaded when the change is saved). */
        ItemNode chooseFile(String link, Path file) {
            WebElement section = element.findElement(binarySection(link));
            int before = section.findElements(By.cssSelector("binary-slot-file")).size();
            section.findElement(By.cssSelector("input[aria-label='Choose a file for " + link + "']")).sendKeys(file.toAbsolutePath().toString());
            await().until(d -> section.findElements(By.cssSelector("binary-slot-file")).size() > before);
            return this;
        }

        /** In edit mode: the newest stored binary offered for this binary link, picked to attach. */
        ItemNode chooseStored(String link) {
            WebElement section = element.findElement(binarySection(link));
            section.findElement(By.xpath(".//button[normalize-space()='Choose stored…']")).click();
            By list = By.cssSelector("stored-binaries[aria-label='Stored binaries for " + link + "']");
            await().until(d -> !d.findElement(list).findElements(By.cssSelector(".stored-binary")).isEmpty());
            driver.findElement(list).findElement(By.cssSelector(".stored-binary")).click();
            await().until(ExpectedConditions.invisibilityOfElementLocated(list));
            return this;
        }

        /** In edit mode: a property of the nth binary (from 1) pending to attach through this binary link, typed over. */
        ItemNode setAttachingField(String link, int n, String property, String value) {
            typeInto(element.findElement(By.cssSelector("binary-section[aria-label='" + link + "'] binary-slot-file:nth-of-type(" + n
                    + ") input[aria-label='" + property + "']")), value);
            return this;
        }

        /** Clicks the nth binary (from 1) it holds through this binary link, which shows it over the canvas. */
        ItemNode preview(String link, int n) {
            element.findElement(By.cssSelector("binary-section[aria-label='" + link + "'] binary-held:nth-of-type(" + n + ") binary-tile")).click();
            await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("preview-overlay")));
            return this;
        }

        /**
         * Drags the nth binary (from 1) it holds through this binary link out onto empty canvas, (x, y) from the canvas's
         * top-left, where it becomes a binary node; dispatched from the page, as SearchNode.pullOut explains.
         */
        BinaryNode pullOutBinary(String link, int n, int x, int y) {
            WebElement tile = element.findElement(By.cssSelector("binary-section[aria-label='" + link + "'] binary-held:nth-of-type(" + n + ") binary-tile"));
            int before = driver.findElements(By.cssSelector("binary-node")).size();
            dragOntoCanvas(tile, x, y, "the binary");
            await().until(d -> d.findElements(By.cssSelector("binary-node")).size() > before);
            return new BinaryNode(driver.findElements(By.cssSelector("binary-node")).getLast());
        }

        private By binarySection(String link) {
            return By.cssSelector("binary-section[aria-label='" + link + "']");
        }

        /** In edit mode: a value added to a multi-valued property. */
        ItemNode addValue(String path, String value) {
            SearchCanvasPage.this.addValue(element, path, value);
            return this;
        }

        /** In edit mode: a multi-valued property's nth value (from 1) taken out. */
        ItemNode removeValue(String path, int n) {
            SearchCanvasPage.removeValue(element, path, n);
            return this;
        }

        /** In edit mode: a value of a property with a list of values ticked or unticked. */
        ItemNode toggleValue(String path, String label) {
            SearchCanvasPage.toggleValue(element, path, label);
            return this;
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

        /** ⤢ over its links: every item it's linked to (and binary it holds), broken out onto the canvas. */
        ItemNode expand() {
            element.findElement(By.cssSelector("links-header button[aria-label='Expand all links']")).click();
            await().until(d -> !element.findElements(By.cssSelector("links-header button[aria-label='Collapse all links']")).isEmpty());
            return this;
        }

        /** The labels of the items it shows nested through this link (its section, by the link's name). */
        List<String> linked(String link) {
            return element.findElements(By.xpath(".//result-tile-link[@aria-label='" + link + "']//linked-tile")).stream()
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

    /** A binary on the canvas. */
    final class BinaryNode {

        private final WebElement element;

        private BinaryNode(WebElement element) {
            this.element = element;
        }

        /** What it says it is, by fact ("mime type", "size", "uploaded by", …). */
        Map<String, String> facts() {
            Map<String, String> facts = new java.util.LinkedHashMap<>();
            element.findElements(By.cssSelector("binary-node-body > result-rows > result-row")).forEach(row -> facts.put(
                    row.findElement(By.cssSelector(".result-row-name")).getText(), row.findElement(By.cssSelector(".result-row-value")).getText()));
            return facts;
        }

        /** The items holding it, as "{binary link}: {label}". */
        List<String> heldBy() {
            return await().until(d -> {
                List<String> found = element.findElements(By.cssSelector("binary-node-section[aria-label='held by'] linked-link")).stream()
                        .map(l -> l.findElement(By.cssSelector("link-box")).getText() + ": " + l.findElement(By.cssSelector(".linked-tile-label")).getText())
                        .toList();
                return found.isEmpty() ? null : found;
            });
        }

        /** How many binaries are linked to it through this link of its binary type's. */
        int linkedCount(String link) {
            return await().until(d -> {
                List<WebElement> tiles = element.findElements(By.cssSelector("binary-node-section[aria-label='" + link + "'] binary-tile"));
                return tiles.isEmpty() ? null : tiles;
            }).size();
        }

        /** Drags the nth binary (from 1) linked to it through this link out onto empty canvas, as a binary node. */
        BinaryNode pullOutLinked(String link, int n, int x, int y) {
            linkedCount(link);
            WebElement tile = element.findElement(By.cssSelector("binary-node-section[aria-label='" + link + "'] binary-held:nth-of-type(" + n + ") binary-tile"));
            int before = driver.findElements(By.cssSelector("binary-node")).size();
            dragOntoCanvas(tile, x, y, "the binary");
            await().until(d -> d.findElements(By.cssSelector("binary-node")).size() > before);
            return new BinaryNode(driver.findElements(By.cssSelector("binary-node")).getLast());
        }

        /** ⤢: the items holding it, broken out onto the canvas. */
        BinaryNode expand() {
            heldBy();
            element.findElement(By.cssSelector("button[aria-label='Expand the items holding it']")).click();
            await().until(d -> !element.findElements(By.cssSelector("button[aria-label='Collapse the items holding it']")).isEmpty());
            return this;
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

        Draft addValue(String path, String value) {
            SearchCanvasPage.this.addValue(element, path, value);
            return this;
        }

        Draft toggleValue(String path, String label) {
            SearchCanvasPage.toggleValue(element, path, label);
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
