/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * The admin UI's Schema view: the sidebar accordion (item types, traits, controlled lists) and the
 * selected item type's or trait's detail tabs -- for an item type, the Structure tab's Overview,
 * Properties and Links cards, and editing them. Text is read with textContent, as in ItemPanePage.
 */
class SchemaPage {

    private static final By CONTENT = By.cssSelector("schema-view-content");

    private final WebDriver driver;

    private SchemaPage(WebDriver driver) {
        this.driver = driver;
    }

    /** Waits for the schema to load. */
    static SchemaPage of(WebDriver driver) {
        SchemaPage page = new SchemaPage(driver);
        page.await().until(ExpectedConditions.presenceOfElementLocated(By.cssSelector("schema-view")));
        return page;
    }

    /** Opens an accordion section, and waits for its opening animation to finish. */
    SchemaPage openSection(String label) {
        driver.findElement(By.xpath("//schema-view-nav//button[contains(@class,'accordion-tab')][.='" + label + "']")).click();
        await().until(d -> "true".equals(d.findElement(By.xpath(
                "//schema-view-nav//button[contains(@class,'accordion-tab')][.='" + label + "']")).getDomAttribute("aria-expanded")));
        await().until(d -> Boolean.TRUE.equals(((JavascriptExecutor) d).executeScript("return document.getAnimations().length === 0")));
        return this;
    }

    List<String> itemTypeNames() {
        return texts(driver.findElements(By.cssSelector(".schema-item-types-list-item")));
    }

    /** The item types the sidebar marks as having unsaved changes. */
    List<String> unsavedItemTypes() {
        return texts(driver.findElements(By.xpath(
                "//button[contains(@class,'schema-item-types-list-item')][span[contains(@class,'schema-item-types-unsaved')]]")));
    }

    /** Opens the New Item Type dialog from the sidebar. */
    SchemaPage startNewItemType() {
        return openEditor(driver.findElement(By.xpath("//schema-item-types-view/button[.='New Item Type']")));
    }

    /** Adds a new item type through the New Item Type dialog, and waits for it to open. */
    SchemaPage newItemType(String name) {
        startNewItemType().typeInPropertyEditor("Name", name).closePropertyEditor("Add");
        return awaitHeading(name);
    }

    /** Opens the New Trait dialog from the sidebar. */
    SchemaPage startNewTrait() {
        return openEditor(driver.findElement(By.xpath("//schema-traits-view/button[.='New Trait']")));
    }

    /** Adds a new trait through the New Trait dialog, and waits for it to open. */
    SchemaPage newTrait(String name) {
        startNewTrait().typeInPropertyEditor("Name", name).closePropertyEditor("Add");
        return awaitHeading(name);
    }

    /** Adds a new controlled list through the New Controlled List dialog, and waits for it to open. */
    SchemaPage newControlledList(String name) {
        openEditor(driver.findElement(By.xpath("//schema-controlled-lists-view/button[.='New Controlled List']")))
                .typeInPropertyEditor("Name", name).closePropertyEditor("Add");
        return awaitHeading(name);
    }

    /** The controlled lists the sidebar marks as having unsaved changes. */
    List<String> unsavedControlledLists() {
        return texts(driver.findElements(By.xpath(
                "//button[contains(@class,'schema-controlled-lists-list-item')][span[contains(@class,'schema-controlled-lists-unsaved')]]")));
    }

    /** Replaces the text of a controlled list value's "Value" or "Label", by its 1-based row. */
    SchemaPage typeInValue(int row, String column, String text) {
        WebElement input = card("Values").findElement(By.cssSelector("input[aria-label='" + column + " " + row + "']"));
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        input.sendKeys(text);
        return this;
    }

    /** Adds an empty row to a controlled list's values. */
    SchemaPage addValue() {
        card("Values").findElement(By.cssSelector("button[aria-label='Add value']")).click();
        return this;
    }

    /** Marks a saved value for removal, or keeps it after all. */
    SchemaPage toggleRemoveValue(String value) {
        card("Values").findElement(By.xpath(
                ".//button[@aria-label='Remove " + value + "' or @aria-label='Keep " + value + "']")).click();
        return this;
    }

    /** What a value's or label's field says is wrong with it, by row: e.g. "2 Label: Already used as a label." */
    List<String> valueProblems() {
        List<String> problems = new ArrayList<>();
        List<WebElement> rows = card("Values").findElements(By.cssSelector("tbody tr"));
        for (int i = 0; i < rows.size(); i++) {
            List<WebElement> cells = rows.get(i).findElements(By.tagName("td"));
            for (int c = 0; c < 2 && c < cells.size(); c++) {
                for (WebElement problem : cells.get(c).findElements(By.className("controlled-list-field-problem"))) {
                    problems.add((i + 1) + (c == 0 ? " Value: " : " Label: ") + text(problem));
                }
            }
        }
        return problems;
    }

    /** Moves focus out of the Values table, as clicking elsewhere would. */
    SchemaPage leaveValues() {
        card("Overview").findElement(By.cssSelector("input.input-control-field")).click();
        return this;
    }

    /** Picks one of a choice field's options in the Overview card. */
    SchemaPage chooseInOverview(String fieldLabel, String option) {
        WebElement field = card("Overview").findElement(By.xpath(
                ".//popover-button[span[contains(@class,'input-control-name')][.='" + fieldLabel + "']]"));
        field.findElement(By.cssSelector(".popover-button-trigger")).click();
        field.findElement(By.xpath(".//button[contains(@class,'option-list-option')][.='" + option + "']")).click();
        return this;
    }

    /** The traits the sidebar marks as having unsaved changes. */
    List<String> unsavedTraits() {
        return texts(driver.findElements(By.xpath(
                "//button[contains(@class,'schema-traits-list-item')][span[contains(@class,'schema-traits-unsaved')]]")));
    }

    List<String> traitNames() {
        return texts(driver.findElements(By.cssSelector(".schema-traits-list-item")));
    }

    List<String> controlledListNames() {
        return texts(driver.findElements(By.cssSelector(".schema-controlled-lists-list li")));
    }

    /** Selects an item type, waiting for it to be listed if it was only just created. */
    SchemaPage selectItemType(String name) {
        await().until(ExpectedConditions.elementToBeClickable(
                By.xpath("//button[contains(@class,'schema-item-types-list-item')][.='" + name + "']"))).click();
        return awaitHeading(name);
    }

    SchemaPage selectControlledList(String name) {
        driver.findElement(By.xpath("//button[contains(@class,'schema-controlled-lists-list-item')][.='" + name + "']")).click();
        return awaitHeading(name);
    }

    /** A card's table, one row per entry, each row's cells joined with " | ". */
    List<String> cardTableRows(String cardTitle) {
        return settled(() -> card(cardTitle).findElements(By.cssSelector("tbody tr")).stream()
                .map(row -> String.join(" | ", texts(row.findElements(By.cssSelector("td")))))
                .toList());
    }

    /** Clicks a link-styled button inside a card, e.g. an owner in a controlled list's Used by. */
    SchemaPage clickInCard(String cardTitle, String label) {
        card(cardTitle).findElement(By.xpath(".//button[.='" + label + "']")).click();
        return awaitHeading(label);
    }

    SchemaPage selectTrait(String name) {
        driver.findElement(By.xpath("//button[contains(@class,'schema-traits-list-item')][.='" + name + "']")).click();
        return awaitHeading(name);
    }

    /** The highlighted entry in whichever sidebar list is open. */
    String selectedListEntry() {
        return text(driver.findElement(By.cssSelector("schema-view-nav button[aria-current='true']")));
    }

    SchemaPage awaitHeading(String name) {
        await().until(d -> d.findElements(By.cssSelector("schema-view-content h2")).stream().anyMatch(h -> text(h).equals(name)));
        return this;
    }

    String heading() {
        return settled(() -> text(content().findElement(By.tagName("h2"))));
    }

    /** The whole detail area's text, e.g. its placeholder when nothing is selected. */
    String contentText() {
        return text(content());
    }

    List<String> tabs() {
        return texts(content().findElements(By.cssSelector("tab-view-tabs button[role='tab']")));
    }

    SchemaPage openTab(String label) {
        WebElement tab = content().findElement(By.xpath(".//tab-view-tabs/button[@role='tab'][.='" + label + "']"));
        tab.click();
        await().until(d -> "true".equals(tab.getDomAttribute("aria-selected")));
        return this;
    }

    String activeTab() {
        return text(content().findElement(By.cssSelector("tab-view-tabs button[aria-selected='true']")));
    }

    String tabText() {
        return text(content().findElement(By.cssSelector("tab-view-panel")));
    }

    /** The titles of the Structure tab's cards, in order. */
    List<String> structureCards() {
        return texts(content().findElements(By.cssSelector("collapsible-card .collapsible-card-title")));
    }

    SchemaPage toggleCard(String title) {
        card(title).findElement(By.cssSelector(".collapsible-card-toggle")).click();
        return this;
    }

    boolean cardExpanded(String title) {
        return "true".equals(card(title).findElement(By.cssSelector(".collapsible-card-toggle")).getDomAttribute("aria-expanded"));
    }

    /** A Structure card's content, e.g. its placeholder when it's empty. */
    String cardText(String title) {
        return settled(() -> text(card(title).findElement(By.tagName("collapsible-card-body"))));
    }

    /** The buttons in a Structure card's title bar by accessible name, e.g. "New item link" while editing. */
    List<String> cardActions(String title) {
        return card(title).findElements(By.cssSelector("collapsible-card-actions button")).stream()
                .map(button -> button.getDomAttribute("aria-label") != null ? button.getDomAttribute("aria-label") : text(button))
                .toList();
    }

    /** Whether the Properties card's filter is in its title bar. */
    boolean propertyFilterShown() {
        return !card("Properties").findElements(By.cssSelector("collapsible-card-actions input[name='property-filter']")).isEmpty();
    }

    /**
     * An item type's Overview card, label to value. Switches read as Yes/No; text fields read the
     * same whether or not the item type is being edited.
     */
    Map<String, String> itemTypeOverview() {
        return settled(() -> {
            Map<String, String> fields = new LinkedHashMap<>();
            for (WebElement field : card("Overview").findElements(By.cssSelector("item-type-overview > *, trait-overview > *, controlled-list-overview > *"))) {
                fields.put(text(field.findElement(By.cssSelector(".input-control-name"))), fieldValue(field));
            }
            return fields;
        });
    }

    private static String fieldValue(WebElement field) {
        List<WebElement> inputs = field.findElements(By.cssSelector("input.input-control-field"));
        if (!inputs.isEmpty()) {
            return inputs.getFirst().getDomProperty("value");
        }
        List<WebElement> switches = field.findElements(By.cssSelector("[role='switch']"));
        if (!switches.isEmpty()) {
            return "true".equals(switches.getFirst().getDomAttribute("aria-checked")) ? "Yes" : "No";
        }
        List<WebElement> listed = field.findElements(By.cssSelector(".entity-overview-link-list > li"));
        if (!listed.isEmpty()) {
            return String.join(", ", texts(listed));
        }
        List<WebElement> links = field.findElements(By.cssSelector(".entity-overview-link"));
        if (!links.isEmpty()) {
            return String.join(", ", texts(links));
        }
        return text(field.findElement(By.cssSelector(".input-control-value, .popover-button-value, .popover-button-trigger-label")));
    }

    /** Waits for an Overview field to show a value, e.g. one someone else just saved. */
    SchemaPage awaitOverviewEntry(String fieldLabel, String value) {
        await().until(d -> value.equals(itemTypeOverview().get(fieldLabel)));
        return this;
    }

    /** Whether the Overview's fields can be changed right now (inputs rather than plain text). */
    boolean overviewEditable() {
        return !card("Overview").findElements(By.cssSelector("input.input-control-field")).isEmpty();
    }

    SchemaPage edit() {
        headerButton("Edit").click();
        await().until(d -> !headerButtons("Save").isEmpty());
        return this;
    }

    SchemaPage cancel() {
        headerButton("Cancel").click();
        await().until(d -> !headerButtons("Edit").isEmpty());
        return this;
    }

    /** Cancels a new item type or trait, which closes it: nothing is left to show. */
    SchemaPage cancelDraft() {
        headerButton("Cancel").click();
        await().until(d -> d.findElements(By.cssSelector("schema-view-content h2")).isEmpty());
        return this;
    }

    /** Whether the header offers Delete -- only for something saved, and not while it's being edited. */
    boolean canDelete() {
        return !headerButtons("Delete").isEmpty();
    }

    /** Clicks the header's Delete, and returns what the confirmation says it will do. */
    String startDelete() {
        headerButton("Delete").click();
        await().until(d -> !d.findElements(By.tagName("dialog-view")).isEmpty());
        return String.join(" ", texts(dialog().findElements(By.className("definition-delete-consequence"))));
    }

    SchemaPage cancelDelete() {
        dialogButton("Cancel").click();
        await().until(d -> d.findElements(By.tagName("dialog-view")).isEmpty());
        return this;
    }

    /** Confirms a deletion, and waits until what was deleted has closed. */
    SchemaPage confirmDelete() {
        dialogButton("Delete").click();
        await().until(d -> d.findElements(By.cssSelector("schema-view-content h2")).isEmpty());
        return this;
    }

    /** Confirms a deletion the server refuses, and returns the confirmation's error. */
    String confirmDeleteExpectingError() {
        dialogButton("Delete").click();
        await().until(d -> !dialog().findElements(By.className("property-edit-error")).isEmpty());
        return text(dialog().findElement(By.className("property-edit-error")));
    }

    private WebElement dialogButton(String label) {
        return dialog().findElement(By.xpath(".//dialog-actions//button[.='" + label + "']"));
    }

    /** Clicks Save and waits for its error. */
    String saveExpectingError() {
        headerButton("Save").click();
        await().until(d -> !content().findElements(By.cssSelector(".schema-edit-save-error")).isEmpty());
        return text(content().findElement(By.cssSelector(".schema-edit-save-error")));
    }

    /** Saves, and waits until the item type is back out of editing. */
    SchemaPage save() {
        headerButton("Save").click();
        await().until(d -> !headerButtons("Edit").isEmpty());
        return this;
    }

    boolean saveEnabled() {
        return headerButton("Save").isEnabled();
    }

    /** Replaces an Overview text field's value. */
    SchemaPage typeInto(String fieldLabel, String text) {
        WebElement input = card("Overview").findElement(By.xpath(
                ".//input-control[span[contains(@class,'input-control-name')][.='" + fieldLabel + "']]//input"));
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        input.sendKeys(text);
        return this;
    }

    SchemaPage toggleSwitch(String fieldLabel) {
        card("Overview").findElement(By.xpath(
                ".//switch-control[span[contains(@class,'input-control-name')][.='" + fieldLabel + "']]//button[@role='switch']")).click();
        return this;
    }

    /** Marks a property for delete, or unmarks it -- its row's trash/undo button. */
    SchemaPage toggleDeleteProperty(String name) {
        card("Properties").findElement(By.xpath(
                ".//td[contains(@class,'property-tree-actions')]//button[@aria-label='Delete " + name + "' or @aria-label='Keep " + name + "']")).click();
        return this;
    }

    /** Opens the property editor from a property's row. */
    SchemaPage editProperty(String name) {
        card("Properties").findElement(By.cssSelector("td.property-tree-actions button[aria-label='Edit " + name + "']")).click();
        await().until(d -> !d.findElements(By.tagName("dialog-view")).isEmpty());
        return this;
    }

    /** The add buttons at the top of the Properties card, by accessible name. */
    List<String> topLevelAddButtons() {
        return card("Properties").findElements(By.cssSelector(".property-tree-toolbar button")).stream()
                .map(button -> button.getDomAttribute("aria-label"))
                .toList();
    }

    /** Opens the property editor for a new top-level property. */
    SchemaPage newProperty() {
        return openEditor(card("Properties").findElement(By.cssSelector(".property-tree-toolbar button[aria-label='Add property']")));
    }

    /** Opens the group editor for a new top-level group. */
    SchemaPage newGroup() {
        return openEditor(card("Properties").findElement(By.cssSelector(".property-tree-toolbar button[aria-label='Add group']")));
    }

    /** Opens the property editor for a new property at the top level of a link's (unfolded) properties. */
    SchemaPage newLinkProperty(String perspectiveName) {
        return openEditor(linkCard(perspectiveName).findElement(By.cssSelector(".property-tree-toolbar button[aria-label='Add property']")));
    }

    /** Opens the property editor from a property's row in a link's properties. */
    SchemaPage editLinkProperty(String perspectiveName, String name) {
        return openEditor(linkCard(perspectiveName).findElement(By.cssSelector("td.property-tree-actions button[aria-label='Edit " + name + "']")));
    }

    SchemaPage addPropertyTo(String groupName) {
        return openEditor(card("Properties").findElement(By.cssSelector("button[aria-label='Add property to " + groupName + "']")));
    }

    SchemaPage addGroupTo(String groupName) {
        return openEditor(card("Properties").findElement(By.cssSelector("button[aria-label='Add group to " + groupName + "']")));
    }

    /** Waits for a group to appear in the Properties card, e.g. one someone else just saved. */
    SchemaPage awaitGroup(String groupName) {
        await().until(d -> !card("Properties").findElements(group(groupName)).isEmpty());
        return this;
    }

    /** The add, edit, and delete buttons on a group's header in the Properties card, by accessible name. */
    List<String> groupActions(String groupName) {
        return card("Properties").findElement(group(groupName)).findElements(By.cssSelector(
                        ":scope > header .property-tree-add button, :scope > header .property-tree-group-actions button")).stream()
                .map(button -> button.getDomAttribute("aria-label"))
                .toList();
    }

    /** Opens the group editor from a group's header. */
    SchemaPage editGroup(String groupName) {
        return openEditor(card("Properties").findElement(group(groupName))
                .findElement(By.cssSelector(":scope > header button[aria-label='Edit " + groupName + "']")));
    }

    /** Marks a group, with everything in it, for delete, or unmarks it -- its header's trash/undo button. */
    SchemaPage toggleDeleteGroup(String groupName) {
        card("Properties").findElement(group(groupName)).findElement(By.xpath(
                "./header//button[@aria-label='Delete " + groupName + "' or @aria-label='Keep " + groupName + "']")).click();
        return this;
    }

    boolean groupMarkedForDelete(String groupName) {
        return card("Properties").findElement(group(groupName)).getDomAttribute("data-marked-for-delete") != null;
    }

    /** Groups whose name has edits not yet saved. */
    List<String> editedGroups() {
        return texts(card("Properties").findElements(By.cssSelector("section.property-tree-group[data-edited] > header .property-tree-group-name")));
    }

    private static By group(String groupName) {
        return By.cssSelector("section.property-tree-group[aria-label='Group " + groupName + "']");
    }

    /** Scrolled to the middle first, clear of anything pinned at the edges of the view. */
    private SchemaPage openEditor(WebElement button) {
        ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block: 'center'})", button);
        button.click();
        await().until(d -> !d.findElements(By.tagName("dialog-view")).isEmpty());
        return this;
    }

    String propertyEditorTitle() {
        return text(dialog().findElement(By.className("dialog-title")));
    }

    boolean propertyEditorCanApply() {
        return propertyEditorCanApply("Apply");
    }

    /** Whether the open dialog's button with this label (Apply, Add) can be clicked. */
    boolean propertyEditorCanApply(String button) {
        return dialog().findElement(By.xpath(".//dialog-actions//button[.='" + button + "']")).isEnabled();
    }

    /** The property editor's validation message, or empty when there's none. */
    String propertyEditorError() {
        return texts(dialog().findElements(By.className("property-edit-error"))).stream().findFirst().orElse("");
    }

    /** The properties whose rows offer an edit button. */
    List<String> editableProperties() {
        return card("Properties").findElements(By.cssSelector("td.property-tree-actions button[aria-label^='Edit ']")).stream()
                .map(button -> button.getDomAttribute("aria-label").substring("Edit ".length()))
                .toList();
    }

    /** Properties with edits not yet saved. */
    List<String> editedProperties() {
        return card("Properties").findElements(By.cssSelector("tr[data-edited] .property-tree-name")).stream()
                .map(SchemaPage::text)
                .toList();
    }

    /** The open property editor's fields, label to value. */
    Map<String, String> propertyEditorFields() {
        return settled(() -> {
            Map<String, String> fields = new LinkedHashMap<>();
            for (WebElement field : dialog().findElements(By.cssSelector("property-edit-fields > *"))) {
                fields.put(text(field.findElement(By.cssSelector(".input-control-name"))), fieldValue(field));
            }
            return fields;
        });
    }

    SchemaPage typeInPropertyEditor(String fieldLabel, String text) {
        WebElement input = dialog().findElement(By.xpath(
                ".//input-control[span[contains(@class,'input-control-name')][.='" + fieldLabel + "']]//input"));
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        input.sendKeys(text);
        return this;
    }

    /** Picks one of a choice field's options in the property editor. */
    SchemaPage chooseInPropertyEditor(String fieldLabel, String option) {
        WebElement field = dialog().findElement(By.xpath(
                ".//popover-button[span[contains(@class,'input-control-name')][.='" + fieldLabel + "']]"));
        field.findElement(By.cssSelector(".popover-button-trigger")).click();
        field.findElement(By.xpath(".//button[contains(@class,'option-list-option')][.='" + option + "']")).click();
        return this;
    }

    /** The options a choice field in the property editor offers, closing it again afterwards. */
    List<String> propertyEditorOptions(String fieldLabel) {
        WebElement field = dialog().findElement(By.xpath(
                ".//popover-button[span[contains(@class,'input-control-name')][.='" + fieldLabel + "']]"));
        WebElement trigger = field.findElement(By.cssSelector(".popover-button-trigger"));
        trigger.click();
        List<String> options = texts(field.findElements(By.cssSelector(".option-list-option")));
        trigger.click();
        return options;
    }

    SchemaPage applyPropertyEditor() {
        return closePropertyEditor("Apply");
    }

    SchemaPage cancelPropertyEditor() {
        return closePropertyEditor("Cancel");
    }

    SchemaPage closePropertyEditor(String button) {
        dialog().findElement(By.xpath(".//dialog-actions//button[.='" + button + "']")).click();
        await().until(d -> d.findElements(By.tagName("dialog-view")).isEmpty());
        return this;
    }

    private WebElement dialog() {
        return driver.findElement(By.tagName("dialog-view"));
    }

    /** The properties whose rows offer a delete button: the ones this item type declares itself. */
    List<String> deletableProperties() {
        return card("Properties").findElements(By.cssSelector("td.property-tree-actions button:not([aria-label^='Edit '])")).stream()
                .map(button -> button.getDomAttribute("aria-label").replaceFirst("^(Delete|Keep) ", ""))
                .toList();
    }

    List<String> propertiesMarkedForDelete() {
        return card("Properties").findElements(By.cssSelector("tr[data-marked-for-delete] .property-tree-name")).stream()
                .map(SchemaPage::text)
                .toList();
    }

    SchemaPage toggleDeleteLink(String perspectiveName) {
        linkCard(perspectiveName).findElement(By.xpath(
                ".//button[@aria-label='Delete " + perspectiveName + "' or @aria-label='Keep " + perspectiveName + "']")).click();
        return this;
    }

    boolean linkMarkedForDelete(String perspectiveName) {
        return !linkCard(perspectiveName).findElements(By.cssSelector("button[aria-label='Keep " + perspectiveName + "']")).isEmpty();
    }

    /** Fields someone else changed while they were being edited here, e.g. "Description is now “x”". */
    List<String> conflicts() {
        return texts(content().findElements(By.cssSelector("item-type-conflicts li span")));
    }

    SchemaPage awaitConflict() {
        await().until(d -> !conflicts().isEmpty());
        return this;
    }

    SchemaPage keepMine(String fieldLabel) {
        return resolveConflict(fieldLabel, "Keep mine");
    }

    SchemaPage useTheirs(String fieldLabel) {
        return resolveConflict(fieldLabel, "Use theirs");
    }

    private SchemaPage resolveConflict(String fieldLabel, String choice) {
        content().findElement(By.xpath(".//item-type-conflicts//li[@data-field='" + fieldLabel + "']//button[.='" + choice + "']")).click();
        return this;
    }

    /** The item types a trait's Overview lists as implementing it. */
    List<String> traitImplementers() {
        return settled(() -> texts(card("Overview").findElements(By.cssSelector(".entity-overview-link"))));
    }

    /** Follows one of a trait's Overview links to an item type that implements it. */
    SchemaPage followOverviewLink(String name) {
        settled(() -> {
            content().findElement(By.xpath(".//button[contains(@class,'entity-overview-link')][.='" + name + "']")).click();
            return true;
        });
        return awaitHeading(name);
    }

    /**
     * The property tree in reading order, for an item type's Properties card or a trait's Properties
     * tab: each property as its Name, Description, and Type; each group as "Group " and its path from
     * the top level, e.g. "Group publication > publisher"; and any "No properties yet." or "No
     * matching properties." message. Anything inherited has its category after its name, e.g.
     * "trackingCode (trait)".
     */
    List<List<String>> propertyRows() {
        return propertyRows(propertyTable());
    }

    /** Just the properties' names, in reading order. */
    List<String> propertyNames() {
        return texts(propertyTable().findElements(By.cssSelector("table.property-tree-table tbody tr .property-tree-name")));
    }

    /** Opens a trait from the "(trait)" link on one of its properties or groups in the Properties card. */
    SchemaPage followTraitLink(String traitName) {
        card("Properties").findElements(By.cssSelector("button.property-tree-trait-link[aria-label='Open trait " + traitName + "']")).getFirst().click();
        return awaitHeading(traitName);
    }

    static List<List<String>> propertyRows(WebElement container) {
        return container.findElements(By.xpath(".//section[contains(@class,'property-tree-group')]"
                        + " | .//table[contains(@class,'property-tree-table')]/tbody/tr"
                        + " | .//p[contains(@class,'property-tree-empty')]")).stream()
                .map(SchemaPage::propertyRow)
                .toList();
    }

    private static List<String> propertyRow(WebElement row) {
        return switch (row.getTagName()) {
            case "section" -> {
                List<String> path = texts(row.findElements(By.xpath(
                        "ancestor-or-self::section[contains(@class,'property-tree-group')]/header//span[contains(@class,'property-tree-group-name')]")));
                yield List.of("Group " + String.join(" > ", path) + sourceSuffix(row.findElements(By.cssSelector(":scope > header .property-tree-source"))));
            }
            case "p" -> List.of(text(row));
            default -> {
                List<WebElement> cells = row.findElements(By.tagName("td"));
                String name = text(cells.get(0).findElement(By.className("property-tree-name")))
                        + sourceSuffix(cells.get(0).findElements(By.className("property-tree-source")));
                yield List.of(name, text(cells.get(1)), text(cells.get(2)));
            }
        };
    }

    private static String sourceSuffix(List<WebElement> category) {
        return category.isEmpty() ? "" : " " + text(category.getFirst());
    }

    SchemaPage toggleGroup(String name) {
        propertyTable().findElement(group(name)).findElement(By.cssSelector(":scope > header .property-tree-group-toggle")).click();
        return this;
    }

    /** Narrows the properties to those whose name or description contains the text. */
    SchemaPage filterProperties(String text) {
        WebElement input = propertyTable().findElement(By.cssSelector("input[name='property-filter']"));
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        input.sendKeys(text);
        return this;
    }

    SchemaPage clearPropertyFilter() {
        propertyTable().findElement(By.cssSelector("input[name='property-filter'] + .filter-clear")).click();
        return this;
    }

    /**
     * Each link in an item type's Links card, in reading order: the label over the arrow out, the
     * label under the arrow back, and the target's box.
     */
    List<List<String>> linkDiagrams() {
        return content().findElements(By.tagName("item-type-link-view")).stream()
                .map(card -> texts(card.findElements(By.cssSelector(".item-type-link-arrow-label, .item-type-link-box"))))
                .toList();
    }

    /** Waits for a link's card to show, e.g. after a schema change made elsewhere arrives. */
    SchemaPage awaitLinkCard(String perspectiveName) {
        await().until(d -> !content().findElements(By.xpath(".//item-type-link-view[.//span[contains(@class,'item-type-link-arrow-label')]"
                + "[starts-with(.,'" + perspectiveName + " (')]]")).isEmpty());
        return this;
    }

    /** Unfolds a link, if it isn't already -- saved links start folded down to their arrows. */
    SchemaPage expandLink(String perspectiveName) {
        if (!linkExpanded(perspectiveName)) {
            linkCard(perspectiveName).findElement(By.cssSelector(".item-type-link-toggle")).click();
        }
        return this;
    }

    boolean linkExpanded(String perspectiveName) {
        return "true".equals(linkCard(perspectiveName).findElement(By.cssSelector(".item-type-link-toggle")).getDomAttribute("aria-expanded"));
    }

    /** The descriptions a link card's (i) icons show on hover, in reading order. */
    List<String> linkDescriptions(String perspectiveName) {
        return linkCard(perspectiveName).findElements(By.cssSelector(".item-type-link-description")).stream()
                .map(icon -> icon.getDomAttribute("title"))
                .toList();
    }

    /** The edit and delete buttons for a link itself, by accessible name. */
    List<String> linkActions(String perspectiveName) {
        return linkCard(perspectiveName).findElements(By.cssSelector(
                        ".item-type-link-actions button, .item-type-link-arrow-middle button")).stream()
                .map(button -> button.getDomAttribute("aria-label"))
                .toList();
    }

    /** Where an inherited link comes from, e.g. "(trait)". */
    String linkSource(String perspectiveName) {
        return text(linkCard(perspectiveName).findElement(By.cssSelector(".item-type-link-source")));
    }

    /** Follows an inherited link's "(trait)" or "(supertype)" link to where it comes from. */
    SchemaPage followLinkSource(String perspectiveName, String sourceName) {
        linkCard(perspectiveName).findElement(By.cssSelector(".item-type-link-source button")).click();
        return awaitHeading(sourceName);
    }

    /** Opens the link editor from a link's edit button. */
    SchemaPage editLink(String perspectiveName) {
        return openEditor(linkCard(perspectiveName).findElement(By.cssSelector("button[aria-label='Edit item link " + perspectiveName + "']")));
    }

    /** Opens the link editor for a new link, from the Links card's title bar. */
    SchemaPage newLink() {
        return openEditor(card("Item links").findElement(By.cssSelector("collapsible-card-actions button[aria-label='New item link']")));
    }

    /** Opens the binary link editor for a new binary link, from the Binary links card's title bar. */
    SchemaPage newBinaryLink() {
        return openEditor(card("Binary links").findElement(By.cssSelector("collapsible-card-actions button[aria-label='New binary link']")));
    }

    /** Opens the binary link editor from a binary link's edit button. */
    SchemaPage editBinaryLink(String name) {
        return openEditor(linkCard(name).findElement(By.cssSelector("button[aria-label='Edit binary link " + name + "']")));
    }

    /**
     * The open link editor's fields, label to value: "Links to", then each direction's fields as
     * "heading: label", e.g. "Book to Author: Name".
     */
    Map<String, String> linkEditorFields() {
        return settled(() -> {
            Map<String, String> fields = new LinkedHashMap<>();
            WebElement target = dialog().findElement(By.cssSelector("link-edit-fields > :first-child"));
            fields.put(text(target.findElement(By.cssSelector(".input-control-name"))), fieldValue(target));
            for (WebElement section : dialog().findElements(By.cssSelector("section.link-edit-direction"))) {
                String heading = text(section.findElement(By.tagName("h3")));
                for (WebElement field : section.findElements(By.cssSelector("property-edit-fields > *"))) {
                    fields.put(heading + ": " + text(field.findElement(By.cssSelector(".input-control-name"))), fieldValue(field));
                }
            }
            return fields;
        });
    }

    /** Replaces a field's value in one direction of the link editor, by that direction's heading. */
    SchemaPage typeInLinkEditor(String direction, String fieldLabel, String text) {
        WebElement input = dialog().findElement(By.xpath(".//section[contains(@class,'link-edit-direction')][h3[.='" + direction + "']]"
                + "//input-control[span[contains(@class,'input-control-name')][.='" + fieldLabel + "']]//input"));
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        input.sendKeys(text);
        return this;
    }

    /** The link card whose arrows carry this perspective name. */
    WebElement linkCard(String perspectiveName) {
        return content().findElement(By.xpath(".//item-type-link-view[.//span[contains(@class,'item-type-link-arrow-label')][starts-with(.,'"
                + perspectiveName + " (')]]"));
    }

    static void toggleLinkProperties(WebElement card) {
        card.findElement(By.cssSelector(".item-type-link-properties-toggle")).click();
    }

    /** The State Machines tab's cards' titles: its machines' names. */
    List<String> stateMachineNames() {
        return texts(content().findElements(By.cssSelector("item-type-state-machines collapsible-card .collapsible-card-title")));
    }

    /** The NORMAL states drawn in one machine's diagram (START/END are unlabeled dots). */
    List<String> stateNames(String machineName) {
        return texts(machine(machineName).findElements(By.cssSelector(".sm-state-label")));
    }

    int pseudoStateCount(String machineName) {
        return machine(machineName).findElements(By.cssSelector(".sm-pseudo-fill")).size();
    }

    /** The transition labels drawn in one machine's diagram. */
    List<String> transitionNames(String machineName) {
        return texts(machine(machineName).findElements(By.cssSelector(".diagram-edge-label")));
    }

    /** Opens a machine's editor from its card's Edit button. */
    StateMachineEditorPage editStateMachine(String machineName) {
        machine(machineName).findElement(By.xpath(".//collapsible-card-actions/button[.='Edit']")).click();
        return StateMachineEditorPage.of(driver);
    }

    private WebElement machine(String name) {
        return content().findElement(By.xpath(
                ".//item-type-state-machines/collapsible-card[.//span[contains(@class,'collapsible-card-title')][.='" + name + "']]"));
    }

    private <T> T settled(Supplier<T> read) {
        return await().until(d -> read.get());
    }

    private WebElement content() {
        return driver.findElement(CONTENT);
    }

    private WebElement card(String title) {
        return content().findElement(By.xpath(
                ".//collapsible-card[.//span[contains(@class,'collapsible-card-title')][.='" + title + "']]"));
    }

    /**
     * An item type's properties are in its Properties card -- the Links card holds link property tables too -- while a
     * trait's are on its own Properties tab.
     */
    private WebElement propertyTable() {
        List<WebElement> cards = content().findElements(By.xpath(
                ".//collapsible-card[.//span[contains(@class,'collapsible-card-title')][.='Properties']]"));
        return cards.isEmpty() ? content() : cards.getFirst();
    }

    private WebElement headerButton(String label) {
        return headerButtons(label).getFirst();
    }

    private List<WebElement> headerButtons(String label) {
        return content().findElements(By.xpath(".//definition-actions//button[.='" + label + "']"));
    }

    static List<String> texts(List<WebElement> elements) {
        return elements.stream().map(SchemaPage::text).toList();
    }

    static String text(WebElement element) {
        return element.getDomProperty("textContent").trim();
    }

    /** Tries again if React replaces an element mid-read, as it does just after a selection changes. */
    private WebDriverWait await() {
        return (WebDriverWait) new WebDriverWait(driver, Duration.ofSeconds(15)).ignoring(StaleElementReferenceException.class);
    }
}
