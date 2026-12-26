/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.ntrloc.ui.SchemaPage.text;
import static org.ntrloc.ui.SchemaPage.texts;

import java.time.Duration;
import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.interactions.WheelInput;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * An item type's Access Categories tab in the Schema view: the category list with its create/edit/delete
 * dialogs, and the item type's category decision pipeline diagram -- read-only on the tab, edited in
 * its editor dialog (Edit), which shows Close until something changes, then Cancel and Save.
 */
class AccessCategoriesPage {

    private static final By VIEW = By.tagName("access-categories-view");
    private static final By DIALOG = By.tagName("category-dialog-view");
    private static final By DIAGRAM = By.cssSelector("svg.category-pipeline-diagram-svg");
    private static final By CANVAS = By.cssSelector(".category-pipeline-diagram-scroll");
    private static final By EDITOR = By.cssSelector("dialog-view category-pipeline-view.category-pipeline-editing");

    private final WebDriver driver;

    private AccessCategoriesPage(WebDriver driver) {
        this.driver = driver;
    }

    /** Selects the item type and opens its Access Categories tab. */
    static AccessCategoriesPage open(SchemaPage schema, WebDriver driver, String itemTypeName) {
        schema.selectItemType(itemTypeName).openTab("Access Categories");
        AccessCategoriesPage page = new AccessCategoriesPage(driver);
        page.await().until(ExpectedConditions.presenceOfElementLocated(VIEW));
        return page;
    }

    // --- Categories -----------------------------------------------------------------------------------

    List<String> categoryNames() {
        return await().until(d -> texts(view().findElements(By.cssSelector(".access-category-name"))));
    }

    /** The category panel's status line, e.g. "No categories defined." */
    String categoryStatus() {
        return text(view().findElement(By.cssSelector("p.status")));
    }

    AccessCategoriesPage openNewCategoryDialog() {
        view().findElement(By.xpath(".//button[normalize-space()='+ New Category']")).click();
        return awaitDialog();
    }

    /** Presses + New Category, whatever it opens (in live, the changeset chooser). */
    void pressNewCategory() {
        view().findElement(By.xpath(".//button[normalize-space()='+ New Category']")).click();
    }

    /** Presses the pipeline's Edit, whatever it opens (in live, the changeset chooser). */
    void pressEditPipeline() {
        driver.findElement(By.xpath("//category-pipeline-toolbar//button[normalize-space(.)='Edit']")).click();
    }

    AccessCategoriesPage openEditCategoryDialog(String categoryName) {
        categoryRow(categoryName).findElement(By.xpath(".//button[.='Edit']")).click();
        return awaitDialog();
    }

    String dialogTitle() {
        return text(dialog().findElement(By.cssSelector(".category-dialog-title")));
    }

    String dialogScope() {
        return text(dialog().findElement(By.cssSelector(".category-dialog-scope-readout")));
    }

    String dialogName() {
        return dialog().findElement(By.id("category-name-input")).getDomProperty("value");
    }

    AccessCategoriesPage typeName(String name) {
        return replace(dialog().findElement(By.id("category-name-input")), name);
    }

    AccessCategoriesPage typeDescription(String description) {
        return replace(dialog().findElement(By.id("category-description-input")), description);
    }

    /** Clicks Create or Save, and waits for the dialog to close. */
    AccessCategoriesPage submitDialog() {
        clickDialogButton();
        return awaitDialogClosed();
    }

    /** Clicks Create or Save on a dialog the save is expected to fail for, and returns its error. */
    String submitDialogExpectingError() {
        clickDialogButton();
        return text(await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector(".category-dialog-error"))));
    }

    AccessCategoriesPage cancelDialog() {
        dialog().findElement(By.xpath(".//button[.='Cancel']")).click();
        return awaitDialogClosed();
    }

    AccessCategoriesPage pressEscape() {
        dialog().findElement(By.id("category-name-input")).sendKeys(Keys.ESCAPE);
        return awaitDialogClosed();
    }

    boolean isDialogOpen() {
        return !driver.findElements(DIALOG).isEmpty();
    }

    AccessCategoriesPage createCategory(String name, String description) {
        return openNewCategoryDialog().typeName(name).typeDescription(description).submitDialog();
    }

    /** Clicks a category's Delete, then OK (confirm) or Cancel in the confirmation popup. */
    AccessCategoriesPage deleteCategory(String categoryName, boolean confirm) {
        categoryRow(categoryName).findElement(By.xpath(".//button[.='Delete']")).click();
        WebElement popup = await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("modal-popup-view")));
        popup.findElement(By.xpath(".//button[normalize-space()='" + (confirm ? "OK" : "Cancel") + "']")).click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector("modal-popup-view")));
        return this;
    }

    AccessCategoriesPage awaitCategoryNames(List<String> names) {
        await().until(d -> categoryNames().equals(names));
        return this;
    }

    // --- Pipeline diagram ----------------------------------------------------------------------------

    /** The pipeline area's text when there's no diagram, e.g. "No category decision pipeline defined." */
    String pipelineAreaText() {
        return text(await().until(d -> d.findElement(By.tagName("access-categories-pipeline-area"))));
    }

    /** Waits for the diagram to be measured and drawn. */
    AccessCategoriesPage awaitDiagram() {
        await().until(d -> d.findElements(DIAGRAM).stream().anyMatch(svg -> svg.getDomAttribute("viewBox") != null));
        return this;
    }

    List<String> blockTitles() {
        return texts(diagram().findElements(By.cssSelector(".mp-node-title")));
    }

    List<String> signalTitles() {
        return texts(diagram().findElements(By.cssSelector(".mp-signal-node-title")));
    }

    List<String> categoryChips() {
        return texts(diagram().findElements(By.cssSelector(".mp-category-chip-text")));
    }

    /** Every piece of text drawn in the diagram, in document order. */
    List<String> diagramTexts() {
        return texts(diagram().findElements(By.tagName("text")));
    }

    int carrierEdgeCount() {
        return diagram().findElements(By.cssSelector(".mp-edge-path")).size();
    }

    int signalEdgeCount() {
        return diagram().findElements(By.cssSelector(".mp-signal-edge-path")).size();
    }

    String viewBox() {
        return diagram().getDomAttribute("viewBox");
    }

    /** Drags the empty canvas by this many screen pixels. */
    AccessCategoriesPage pan(int dx, int dy) {
        WebElement canvas = driver.findElement(CANVAS);
        // From near the top-left corner, clear of any node.
        int fromX = -canvas.getRect().getWidth() / 2 + 10;
        int fromY = -canvas.getRect().getHeight() / 2 + 10;
        new Actions(driver).moveToElement(canvas, fromX, fromY).clickAndHold().moveByOffset(dx, dy).release().perform();
        return this;
    }

    /** Scrolls the mouse wheel over the canvas, which pans it. */
    AccessCategoriesPage scroll(int dx, int dy) {
        new Actions(driver).scrollFromOrigin(WheelInput.ScrollOrigin.fromElement(driver.findElement(CANVAS)), dx, dy).perform();
        return this;
    }

    AccessCategoriesPage openContextMenu(String blockTitle) {
        new Actions(driver).contextClick(node(blockTitle).findElement(By.cssSelector(".mp-node-title"))).perform();
        await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector(".mp-context-menu")));
        return this;
    }

    List<String> contextMenuItems() {
        return texts(driver.findElements(By.cssSelector(".mp-context-menu .mp-context-menu-item")));
    }

    boolean isContextMenuOpen() {
        return !driver.findElements(By.cssSelector(".mp-context-menu")).isEmpty();
    }

    AccessCategoriesPage chooseContextMenuItem(String label) {
        driver.findElement(By.xpath("//div[contains(@class,'mp-context-menu')]/button[.='" + label + "']")).click();
        await().until(d -> !isContextMenuOpen());
        return this;
    }

    /** Clicks the overlay behind an open context menu, away from the menu, which dismisses it. */
    AccessCategoriesPage dismissContextMenu() {
        WebElement overlay = driver.findElement(By.cssSelector(".mp-context-menu-overlay"));
        new Actions(driver).moveToElement(overlay, -overlay.getRect().getWidth() / 2 + 5, -overlay.getRect().getHeight() / 2 + 5).click().perform();
        await().until(d -> !isContextMenuOpen());
        return this;
    }

    boolean isEditingLayout() {
        return !driver.findElements(EDITOR).isEmpty();
    }

    /** Opens the pipeline's editor dialog. */
    AccessCategoriesPage editLayout() {
        driver.findElement(By.xpath("//category-pipeline-toolbar//button[normalize-space(.)='Edit']")).click();
        await().until(d -> isEditingLayout());
        awaitDiagram();
        return this;
    }

    /** The editor's buttons, left to right: Close, or Cancel and Save. */
    List<String> editorButtons() {
        return texts(editorActions().findElements(By.tagName("button")));
    }

    /** Saves, waiting for the save to finish and the editor to close. */
    AccessCategoriesPage saveLayout() {
        editorButton("Save").click();
        await().until(d -> !isEditingLayout());
        return this;
    }

    String saveLayoutExpectingError() {
        editorButton("Save").click();
        return text(await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector(".mp-edit-error"))));
    }

    AccessCategoriesPage cancelLayout() {
        editorButton("Cancel").click();
        await().until(d -> !isEditingLayout());
        return this;
    }

    AccessCategoriesPage closeEditor() {
        editorButton("Close").click();
        await().until(d -> !isEditingLayout());
        return this;
    }

    /** Presses Escape in the editor -- which closes it only while there's nothing to lose. */
    AccessCategoriesPage pressEscapeInEditor() {
        new Actions(driver).sendKeys(Keys.ESCAPE).perform();
        return this;
    }

    AccessCategoriesPage undo() {
        new Actions(driver).keyDown(Keys.CONTROL).sendKeys("z").keyUp(Keys.CONTROL).perform();
        return this;
    }

    /** Selects the first carrier connection, by pressing halfway along its line. */
    AccessCategoriesPage selectFirstConnection() {
        // Where on screen the line's midpoint is, which only the browser knows; the press is a real one.
        @SuppressWarnings("unchecked")
        List<Number> at = (List<Number>) ((JavascriptExecutor) driver).executeScript("""
                const path = arguments[0]
                const p = path.getPointAtLength(path.getTotalLength() / 2)
                const m = path.getScreenCTM()
                return [p.x * m.a + m.e, p.y * m.d + m.f]
                """, diagram().findElement(By.cssSelector(".mp-edge-hit")));
        new Actions(driver).moveToLocation(at.get(0).intValue(), at.get(1).intValue()).click().perform();
        await().until(d -> edgeHandleCount() == 1);
        return this;
    }

    /** Waits for the editor's buttons to be these (see editorButtons). */
    AccessCategoriesPage awaitEditorButtons(String... labels) {
        await().until(d -> editorButtons().equals(List.of(labels)));
        return this;
    }

    // --- Building in the editor -----------------------------------------------------------------------

    /**
     * Drags an item from the editor's palette (hovering its category open) onto the canvas, at this
     * fraction of the canvas's width and height. The new block or condition is selected.
     */
    AccessCategoriesPage addFromPalette(String category, String item, double atX, double atY) {
        WebElement editor = driver.findElement(EDITOR);
        new Actions(driver).moveToElement(editor.findElement(By.cssSelector(".diagram-palette-category[aria-label='" + category + "']"))).perform();
        WebElement entry = await().until(d -> editor.findElement(By.xpath(".//button[contains(@class,'diagram-palette-item')][normalize-space(.)='" + item + "']")));
        WebElement canvas = editor.findElement(CANVAS);
        int x = (int) (canvas.getRect().getWidth() * (atX - 0.5));
        int y = (int) (canvas.getRect().getHeight() * (atY - 0.5));
        new Actions(driver).clickAndHold(entry).moveByOffset(40, 40).moveToElement(canvas, x, y).release().perform();
        return this;
    }

    /** Selects a block by pressing on its title. */
    AccessCategoriesPage selectBlock(String blockTitle) {
        new Actions(driver).moveToElement(node(blockTitle).findElement(By.cssSelector(".mp-node-title"))).click().perform();
        return this;
    }

    /** Chooses an option in one of the Details panel's pickers (Subject, Reads, Test), by its label. */
    AccessCategoriesPage chooseInDetails(String fieldLabel, String option) {
        WebElement field = details().findElement(By.xpath(".//*[self::subject-picker or self::test-picker][span[contains(@class,'input-control-name')][.='"
                + fieldLabel + "']]"));
        field.findElement(By.cssSelector(".popover-button-trigger")).click();
        await().until(d -> field.findElement(By.xpath(".//button[contains(@class,'option-list-option')][normalize-space(.)='" + option + "']"))).click();
        return this;
    }

    /**
     * Chooses an option in one row of a Details picker whose subject passes through several things: row 0 is the first
     * dropdown, row 1 the one that appears for what row 0 chose (an item, or a link), and so on.
     */
    AccessCategoriesPage chooseInDetails(String fieldLabel, int row, String option) {
        WebElement field = details().findElement(By.xpath(".//subject-picker[span[contains(@class,'input-control-name')][.='" + fieldLabel + "']]"));
        await().until(d -> field.findElements(By.cssSelector(".popover-button-trigger")).size() > row);
        field.findElements(By.cssSelector(".popover-button-trigger")).get(row).click();
        await().until(d -> field.findElement(By.xpath(".//button[contains(@class,'option-list-option')][normalize-space(.)='" + option + "']"))).click();
        return this;
    }

    /** A counting condition's "How many": "any of them", "all of them", "at least", ... */
    AccessCategoriesPage chooseHowMany(String label) {
        WebElement header = howManyHeader();
        header.findElement(By.cssSelector(".popover-button-trigger")).click();
        await().until(d -> header.findElement(By.xpath(".//button[contains(@class,'option-list-option')][normalize-space(.)='" + label + "']"))).click();
        return this;
    }

    String howMany() {
        return howManyHeader().findElement(By.cssSelector(".popover-button-trigger")).getText();
    }

    /** The count "at least", "at most" and "exactly" take, replacing the one there. */
    AccessCategoriesPage typeHowMany(int count) {
        WebElement input = details().findElement(By.cssSelector("input[aria-label='How many']"));
        input.sendKeys(Keys.BACK_SPACE, String.valueOf(count));
        return this;
    }

    /** Flips one of the Details panel's switches by its name, e.g. "Otherwise". */
    AccessCategoriesPage toggleSwitch(String label) {
        details().findElement(By.cssSelector("[role='switch'][aria-label='" + label + "']")).click();
        return this;
    }

    /** What the Details panel says the selection is, e.g. "Select" or "Condition group". */
    String detailsKind() {
        return details().findElement(By.cssSelector(".diagram-inspector-kind")).getText();
    }

    /** The Details panel's numbered tests or conditions, e.g. "Test 1", "Condition 2". */
    List<String> detailsHeadings() {
        return details().findElements(By.cssSelector("condition-test-header > span")).stream().map(WebElement::getText).toList();
    }

    /** What the selected block still needs before it can be saved. */
    List<String> detailsProblems() {
        return details().findElements(By.cssSelector(".diagram-inspector-problem")).stream().map(WebElement::getText).toList();
    }

    /** Clicks a button in the Details panel by its text ("Add test", "Add condition") or label ("Remove test 2"). */
    AccessCategoriesPage clickInDetails(String label) {
        details().findElement(By.xpath(".//button[normalize-space(.)='" + label + "' or @aria-label='" + label + "']")).click();
        return this;
    }

    /** The Details panel's buttons, by text or label, in order. */
    List<String> detailsButtons() {
        return details().findElements(By.cssSelector("button:not(.popover-button-trigger)")).stream()
                .map(b -> b.getText().isBlank() ? b.getDomAttribute("aria-label") : b.getText()).toList();
    }

    /** How many of a group of tests have to hold: "all", "any" or "none". */
    String groupQuantity() {
        return details().findElement(By.cssSelector("test-section-header .popover-button-trigger")).getText();
    }

    AccessCategoriesPage chooseGroupQuantity(String label) {
        WebElement header = details().findElement(By.cssSelector("test-section-header"));
        header.findElement(By.cssSelector(".popover-button-trigger")).click();
        await().until(d -> header.findElement(By.xpath(".//button[contains(@class,'option-list-option')][normalize-space(.)='" + label + "']"))).click();
        return this;
    }

    /** Ticks categories in one of the Details panel's checklists ("Adds", "Removes", "Sets"); the first such field. */
    AccessCategoriesPage chooseCategories(String fieldName, String... names) {
        WebElement field = details().findElement(By.xpath(".//popover-button[span[contains(@class,'input-control-name')][.='" + fieldName + "']]"));
        field.findElement(By.cssSelector(".popover-button-trigger")).click();
        for (String name : names) {
            await().until(d -> field.findElement(By.xpath(".//label[normalize-space(.)='" + name + "']/input"))).click();
        }
        field.findElement(By.cssSelector(".popover-button-trigger")).click();
        return this;
    }

    /** What one of the Details panel's checklists shows chosen, e.g. "Flagged, Hidden" or "None". */
    String chosenCategories(String fieldName) {
        return details().findElement(By.xpath(".//popover-button[span[contains(@class,'input-control-name')][.='" + fieldName + "']]"))
                .findElement(By.cssSelector(".popover-button-trigger")).getText();
    }

    /** Deletes a block or condition with the delete icon its header shows while the pointer is over it. */
    AccessCategoriesPage deleteNode(String title) {
        WebElement node = diagram().findElement(By.xpath(".//*[local-name()='g'][contains(@class,'mp-node')][*[local-name()='text']"
                + "[contains(@class,'mp-node-title') or contains(@class,'mp-signal-node-title')][.='" + title + "']]"));
        new Actions(driver).moveToElement(node.findElement(By.cssSelector("text"))).perform();
        new Actions(driver).moveToElement(node.findElement(By.cssSelector(".mp-header-icon-delete"))).click().perform();
        return this;
    }

    /** Types the selected condition's test value. */
    AccessCategoriesPage typeTestValue(String value) {
        details().findElement(By.cssSelector("test-picker input")).sendKeys(value);
        return this;
    }

    /** Flips the selected block's Conditional switch. */
    AccessCategoriesPage toggleConditional() {
        details().findElement(By.cssSelector("[role='switch']")).click();
        return this;
    }

    /** Draws a connection from the (only) condition's pin to a block's "if". */
    AccessCategoriesPage connectConditionTo(String blockTitle) {
        WebElement pin = diagram().findElement(By.xpath(".//*[local-name()='g'][contains(@class,'mp-node')][*[local-name()='text'][contains(@class,'mp-signal-node-title')]]"
                + "//*[local-name()='g'][contains(@class,'mp-pin-signal')]"));
        WebElement ifPin = node(blockTitle).findElement(By.cssSelector(".mp-pin-signal"));
        new Actions(driver).moveToElement(pin).clickAndHold().moveByOffset(30, 0).moveToElement(ifPin).moveByOffset(1, 1).release().perform();
        return this;
    }

    /** Drags the selected connection's "from" or "to" end this many screen pixels (into empty space, it's deleted). */
    AccessCategoriesPage dragConnectionEnd(String end, int dx, int dy) {
        List<WebElement> ends = diagram().findElements(By.cssSelector(".diagram-edge-end"));
        WebElement handle = ends.get("from".equals(end) ? 0 : 1);
        new Actions(driver).moveToElement(handle).clickAndHold().moveByOffset(dx / 2, dy / 2).moveByOffset(dx - dx / 2, dy - dy / 2).release().perform();
        return this;
    }

    /** Draws a connection from Start (its connector for another connection) to a block's input, its arrow. */
    AccessCategoriesPage connectStartTo(String blockTitle) {
        WebElement from = diagram().findElement(By.cssSelector(".mp-start-connector"));
        WebElement input = node(blockTitle).findElement(By.cssSelector(".mp-pin-arrow"));
        new Actions(driver).moveToElement(from).clickAndHold().moveByOffset(30, 0).moveToElement(input).moveByOffset(1, 1).release().perform();
        return this;
    }

    /** Drags a block (by its title) this many screen pixels. */
    AccessCategoriesPage dragBlock(String blockTitle, int dx, int dy) {
        new Actions(driver).clickAndHold(node(blockTitle).findElement(By.cssSelector(".mp-node-title")))
                .moveByOffset(dx, dy).release().perform();
        return this;
    }

    /** Drags the first edge's bend handle this many screen pixels. */
    AccessCategoriesPage dragFirstEdgeHandle(int dx, int dy) {
        new Actions(driver).clickAndHold(diagram().findElement(By.cssSelector(".mp-edge-handle"))).moveByOffset(dx, dy).release().perform();
        return this;
    }

    /** The first edge bend handle's x, in diagram units. */
    double firstEdgeHandleX() {
        return Double.parseDouble(diagram().findElement(By.cssSelector(".mp-edge-handle")).getDomAttribute("cx"));
    }

    int edgeHandleCount() {
        return diagram().findElements(By.cssSelector(".mp-edge-handle")).size();
    }

    /** A block's drawn position, in diagram units. */
    double[] blockPosition(String blockTitle) {
        WebElement rect = node(blockTitle).findElement(By.cssSelector("rect.mp-node-rect"));
        return new double[] {Double.parseDouble(rect.getDomAttribute("x")), Double.parseDouble(rect.getDomAttribute("y"))};
    }

    private WebElement node(String blockTitle) {
        return diagram().findElement(By.xpath(".//*[local-name()='g'][contains(@class,'mp-node')][*[local-name()='text'][contains(@class,'mp-node-title')][.='"
                + blockTitle + "']]"));
    }

    /** The editor's diagram while it's open (the tab's is still behind it), otherwise the tab's. */
    private WebElement diagram() {
        List<WebElement> editor = driver.findElements(EDITOR);
        return editor.isEmpty() ? driver.findElement(DIAGRAM) : editor.getFirst().findElement(DIAGRAM);
    }

    private WebElement howManyHeader() {
        return details().findElement(By.xpath(".//test-section-header[span[contains(@class,'input-control-name')][.='How many']]"));
    }

    private WebElement details() {
        return driver.findElement(EDITOR).findElement(By.tagName("diagram-inspector-details"));
    }

    private WebElement editorActions() {
        return driver.findElement(By.cssSelector("dialog-view dialog-actions"));
    }

    private WebElement editorButton(String label) {
        return editorActions().findElement(By.xpath(".//button[normalize-space(.)='" + label + "']"));
    }

    private WebElement view() {
        return driver.findElement(VIEW);
    }

    private WebElement dialog() {
        return driver.findElement(DIALOG);
    }

    /**
     * Waits for the row: the list loads after the view appears, so a category created just before open() may not be
     * listed yet.
     */
    private WebElement categoryRow(String categoryName) {
        By row = By.xpath(".//ul[contains(@class,'access-categories-list')]/li[span[contains(@class,'access-category-name')][.='"
                + categoryName + "']]");
        return await().until(d -> view().findElement(row));
    }

    private void clickDialogButton() {
        dialog().findElement(By.xpath(".//category-dialog-actions/button[.='Create' or .='Save']")).click();
    }

    private AccessCategoriesPage awaitDialog() {
        await().until(ExpectedConditions.visibilityOfElementLocated(DIALOG));
        return this;
    }

    private AccessCategoriesPage awaitDialogClosed() {
        await().until(d -> !isDialogOpen());
        return this;
    }

    private AccessCategoriesPage replace(WebElement input, String text) {
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        input.sendKeys(text);
        return this;
    }

    /**
     * A re-render can replace an element while a wait is reading it (a category change re-renders the list once
     * locally, then again when its accessChanged event arrives); try again rather than fail.
     */
    private WebDriverWait await() {
        return (WebDriverWait) new WebDriverWait(driver, Duration.ofSeconds(15)).ignoring(StaleElementReferenceException.class);
    }
}
