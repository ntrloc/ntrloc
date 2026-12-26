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
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * The Access view's Roles tab: item types on the left, their Creators / Viewers / Editors tabs, a kind's list
 * of roles, and the selected role's detail (who it's assigned to, its categories, properties, links, delete), with
 * "Assigned To" editable in edit mode.
 */
class RolesPage {

    private static final By DETAIL = By.cssSelector("roles-detail");
    private static final By DIALOG = By.cssSelector("[role='dialog']");

    private final WebDriver driver;

    private RolesPage(WebDriver driver) {
        this.driver = driver;
    }

    /** Opens the Roles tab of the Access view (already showing). */
    static RolesPage open(WebDriver driver) {
        var page = new RolesPage(driver);
        page.await().until(ExpectedConditions.elementToBeClickable(
                By.xpath("//access-view/tab-view/tab-view-tabs/button[normalize-space()='Roles']"))).click();
        page.await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("access-view-nav[data-fit]")));
        return page;
    }

    // --- Choosing a role ---

    RolesPage itemType(String name) {
        driver.findElement(By.xpath("//access-view-nav[@data-fit]//button[.//span[contains(concat(' ', @class, ' '), ' access-list-label ') and normalize-space()='" + name + "']]")).click();
        return this;
    }

    /** The kind tabs as they read, e.g. "Creators (1)". */
    List<String> kindTabs() {
        return driver.findElements(By.xpath("//access-view-content/tab-view/tab-view-tabs/button")).stream().map(WebElement::getText).toList();
    }

    /** Opens the Creators, Viewers or Editors tab. */
    RolesPage kind(String label) {
        driver.findElement(By.xpath("//access-view-content/tab-view/tab-view-tabs/button[starts-with(normalize-space(), '" + label + "')]")).click();
        return this;
    }

    /** The roles listed on the open kind tab. */
    List<String> roles() {
        return driver.findElements(By.cssSelector("roles-list .roles-list-name")).stream().map(WebElement::getText).toList();
    }

    /** The role selected in the list, or null while none is (e.g. while a new one is being set up). */
    String selectedRole() {
        return driver.findElements(By.cssSelector("roles-list .roles-list-item[aria-current] .roles-list-name")).stream()
                .map(WebElement::getText).findFirst().orElse(null);
    }

    /** Starts a new role of the open kind tab: an empty one, in edit mode. */
    RolesPage newRole() {
        driver.findElement(By.xpath("//roles-list//button[starts-with(normalize-space(), 'New ')]")).click();
        await().until(d -> editing());
        return this;
    }

    RolesPage role(String name) {
        driver.findElement(By.xpath("//roles-list//button[.//span[@class='roles-list-name' and normalize-space()='" + name + "']]")).click();
        await().until(d -> heading().equals(name));
        return this;
    }

    /** The selected role's name, as its Name field reads (in edit mode too). */
    String heading() {
        return field("Name");
    }

    /** What the detail's field labelled `name` ("Name", "Description") reads, editable or not. */
    String field(String name) {
        List<WebElement> control = driver.findElements(fieldLocator(name));
        if (control.isEmpty()) return "";
        List<WebElement> input = control.getFirst().findElements(By.cssSelector("input"));
        return input.isEmpty() ? control.getFirst().findElement(By.cssSelector(".input-control-value")).getText() : input.getFirst().getAttribute("value");
    }

    boolean fieldEditable(String name) {
        return !driver.findElement(fieldLocator(name)).findElements(By.cssSelector("input")).isEmpty();
    }

    /** Replaces the text of the field labelled `name` (in edit mode). */
    RolesPage type(String name, String value) {
        WebElement input = driver.findElement(fieldLocator(name)).findElement(By.cssSelector("input"));
        input.sendKeys(Keys.chord(Keys.COMMAND, "a"), Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        input.sendKeys(value);
        return this;
    }

    private static By fieldLocator(String name) {
        return By.xpath("//roles-detail-fields/input-control[.//span[@class='input-control-name' and normalize-space()='" + name + "']]");
    }

    /** The detail's error messages (a missing name, a save the server refused). */
    List<String> errors() {
        return detail().findElements(By.cssSelector(".roles-error")).stream().map(WebElement::getText).toList();
    }

    boolean saveEnabled() {
        return detail().findElement(By.xpath("./roles-detail-header//button[normalize-space()='Save']")).isEnabled();
    }

    // --- The role's detail ---

    /** Who the role is assigned to, in the order shown: each "G name" (a group) or "U name" (a user). */
    List<String> assignees() {
        return section("Assigned To").findElements(By.cssSelector(".roles-assignee")).stream()
                .map(h -> h.findElement(By.cssSelector(".roles-assignee-kind")).getText() + " "
                        + h.getText().substring(h.findElement(By.cssSelector(".roles-assignee-kind")).getText().length()).trim())
                .toList();
    }

    List<String> categories() {
        return section("Categories").findElements(By.cssSelector("[data-kind='category']")).stream().map(WebElement::getText).toList();
    }

    boolean hasSection(String heading) {
        return !detail().findElements(By.xpath("./roles-section[h3[normalize-space()='" + heading + "']]")).isEmpty();
    }

    /** The table's column headings under the section `heading` ("Properties" or "Links"). */
    List<String> columns(String heading) {
        return section(heading).findElements(By.cssSelector("thead th")).stream().map(WebElement::getText).toList();
    }

    /** Each property's name and whether its Granted switch is on, in the order shown. */
    Map<String, Boolean> propertyGrants() {
        Map<String, Boolean> grants = new LinkedHashMap<>();
        for (WebElement row : section("Properties").findElements(By.cssSelector("tbody tr"))) {
            grants.put(row.findElement(By.cssSelector("td")).getText(), switchOn(row.findElements(By.cssSelector("[role='switch']")).getLast()));
        }
        return grants;
    }

    /** Whether the property's Granted switch can be changed (in edit mode, unless it's locked on). */
    boolean propertyToggleable(String name) {
        return !"true".equals(propertySwitch(name).getAttribute("aria-readonly"));
    }

    /** What the property's Available column reads ("Any", or its values by label); "" where it has none. */
    String available(String property) {
        WebElement cell = availableCell(property);
        List<WebElement> trigger = cell.findElements(By.cssSelector(".popover-button-trigger-label"));
        return trigger.isEmpty() ? cell.getText().trim() : trigger.getFirst().getText().trim();
    }

    /** Whether the property has Available values to set (in edit mode): only granted controlled-list properties do. */
    boolean hasAvailable(String property) {
        return !availableCell(property).findElements(By.cssSelector(".popover-button-trigger")).isEmpty();
    }

    /** Opens the property's Available picker (in edit mode) and ticks or unticks each of these values, by label. */
    RolesPage toggleAvailable(String property, String... values) {
        availableCell(property).findElement(By.cssSelector(".popover-button-trigger")).click();
        return tickInPicker(values);
    }

    /** In the open picker, ticks or unticks each option by label, then closes it. */
    private RolesPage tickInPicker(String... labels) {
        await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("popover-button-popover")));
        for (String label : labels) {
            click(driver.findElement(By.xpath("//popover-button-popover//label[contains(@class,'checkbox-option-list-option') and normalize-space()='" + label + "']/input")));
        }
        return closePicker();
    }

    /** What the property's Selected column reads: its pre-filled values by label, "" where none. */
    String selected(String property) {
        return cellText(propertyCell(property, "Selected"));
    }

    /** Chooses a single-value property's Selected value by label ("None" for none), in edit mode. */
    RolesPage chooseSelected(String property, String label) {
        propertyCell(property, "Selected").findElement(By.cssSelector(".popover-button-trigger")).click();
        return chooseInPicker(label);
    }

    /** Ticks or unticks each of these Selected values of a set or list property, by label, in edit mode. */
    RolesPage toggleSelected(String property, String... labels) {
        propertyCell(property, "Selected").findElement(By.cssSelector(".popover-button-trigger")).click();
        return tickInPicker(labels);
    }

    private WebElement propertyCell(String property, String column) {
        int index = columns("Properties").indexOf(column) + 1;
        return section("Properties").findElement(By.xpath(".//tbody/tr[td[1][normalize-space()='" + property + "']]/td[" + index + "]"));
    }

    /** A picker's own text, or the cell's where it has none (outside edit mode). */
    private static String cellText(WebElement cell) {
        List<WebElement> trigger = cell.findElements(By.cssSelector(".popover-button-trigger-label"));
        return trigger.isEmpty() ? cell.getText().trim() : trigger.getFirst().getText().trim();
    }

    /** In the open single-choice picker, chooses the option by label; choosing closes it. */
    private RolesPage chooseInPicker(String label) {
        await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("popover-button-popover")));
        click(driver.findElement(By.xpath("//popover-button-popover//button[contains(@class,'option-list-option') and normalize-space()='" + label + "']")));
        await().until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector("popover-button-popover")));
        return this;
    }

    private WebElement availableCell(String property) {
        int column = columns("Properties").indexOf("Available") + 1;
        return section("Properties").findElement(By.xpath(".//tbody/tr[td[1][normalize-space()='" + property + "']]/td[" + column + "]"));
    }

    /** Flips the property's Granted switch (in edit mode). */
    RolesPage toggleProperty(String name) {
        propertySwitch(name).click();
        return this;
    }

    private WebElement propertySwitch(String name) {
        return section("Properties").findElement(By.cssSelector("[role='switch'][aria-label='" + name + " granted']"));
    }

    /**
     * A link list's block under Links, by its name: the categories the item at the other end must carry (none for
     * any), and each of the link's switches by its label.
     */
    LinkRow link(String name) {
        WebElement header = linkBlock(name).findElement(By.cssSelector("roles-link-header"));
        List<String> categories = header.findElements(By.cssSelector("roles-link-categories [data-kind='category']")).stream()
                .map(WebElement::getText).toList();
        Map<String, Boolean> switches = new LinkedHashMap<>();
        for (WebElement labeled : header.findElements(By.cssSelector("roles-link-switch"))) {
            switches.put(labeled.findElement(By.cssSelector("span")).getText(), switchOn(labeled.findElement(By.cssSelector("[role='switch']"))));
        }
        return new LinkRow(categories, switches);
    }

    record LinkRow(List<String> categories, Map<String, Boolean> switches) {}

    /** Opens the link list's "Choose categories" and ticks or unticks each of these categories, by label. */
    RolesPage toggleLinkCategories(String link, String... categories) {
        linkBlock(link).findElement(By.xpath(".//roles-link-categories//button[normalize-space()='Choose categories']")).click();
        return tickInPicker(categories);
    }

    /**
     * What a link property's cell in that column reads: its Available values ("Any", or by label), or a
     * creator's Selected values by label.
     */
    String linkAvailable(String link, String property, String column) {
        return cellText(linkCell(link, property, column));
    }

    /** Chooses a creator's Selected value for a single-value link property, by label, in edit mode. */
    RolesPage chooseLinkSelected(String link, String property, String label) {
        linkCell(link, property, "Selected").findElement(By.cssSelector(".popover-button-trigger")).click();
        return chooseInPicker(label);
    }

    /** Opens a link property's Available picker in that column and ticks or unticks each of these values, by label. */
    RolesPage toggleLinkAvailable(String link, String property, String column, String... values) {
        linkCell(link, property, column).findElement(By.cssSelector(".popover-button-trigger")).click();
        return tickInPicker(values);
    }

    private WebElement linkCell(String link, String property, String column) {
        int index = linkColumns(link).indexOf(column) + 1;
        return linkBlock(link).findElement(By.xpath(".//tbody/tr[td[1][normalize-space()='" + property + "']]/td[" + index + "]"));
    }

    /** The columns of a link list's property table. */
    List<String> linkColumns(String link) {
        return linkBlock(link).findElements(By.cssSelector("thead th")).stream().map(WebElement::getText).toList();
    }

    /** Each of a link list's properties by name, and whether its switch in that column ("Add", "Edit", "View") is on. */
    Map<String, Boolean> linkProperties(String link, String column) {
        Map<String, Boolean> on = new LinkedHashMap<>();
        for (WebElement row : linkBlock(link).findElements(By.cssSelector("tbody tr"))) {
            String property = row.findElement(By.cssSelector("td")).getText();
            on.put(property, switchOn(linkSwitch(link, property + " " + column)));
        }
        return on;
    }

    /** Whether a link property's switch in that column can be changed (in edit mode, unless it's locked). */
    boolean linkPropertyToggleable(String link, String property, String column) {
        return !"true".equals(linkSwitch(link, property + " " + column).getAttribute("aria-readonly"));
    }

    /** Flips one of a link list's own switches by its label ("Add", "Edit", "Remove", "View"), in edit mode. */
    RolesPage toggleLink(String name, String label) {
        linkSwitch(name, label).click();
        return this;
    }

    /** Flips a link property's switch in that column, in edit mode. */
    RolesPage toggleLinkProperty(String link, String property, String column) {
        linkSwitch(link, property + " " + column).click();
        return this;
    }

    private WebElement linkBlock(String name) {
        return section("Links").findElement(By.cssSelector("roles-link[data-link='" + name + "']"));
    }

    private WebElement linkSwitch(String link, String what) {
        return linkBlock(link).findElement(By.cssSelector("[role='switch'][aria-label='" + link + " " + what.toLowerCase() + "']"));
    }

    RolesPage toggleCanDelete() {
        section("Delete").findElement(By.cssSelector("[role='switch']")).click();
        return this;
    }

    boolean canDelete() {
        return switchOn(section("Delete").findElement(By.cssSelector("[role='switch']")));
    }

    /** Whether any switch on the detail can be changed (none can outside edit mode). */
    boolean anySwitchEditable() {
        return detail().findElements(By.cssSelector("[role='switch']")).stream().anyMatch(s -> !"true".equals(s.getAttribute("aria-readonly")));
    }

    // --- Editing ---

    /** The notice shown while editing a role that has since changed in the changeset; "" when there's none. */
    String changedMeanwhile() {
        return driver.findElements(By.cssSelector(".roles-changed-meanwhile")).stream().findFirst().map(WebElement::getText).orElse("");
    }

    RolesPage takeTheirChanges() {
        detail().findElement(By.xpath(".//button[normalize-space()='Take their changes']")).click();
        return this;
    }

    /** Presses Edit without waiting for editing to start (live asks for a changeset first). */
    RolesPage pressEdit() {
        detail().findElement(By.xpath(".//button[normalize-space()='Edit']")).click();
        return this;
    }

    RolesPage edit() {
        return headerButton("Edit");
    }

    RolesPage save() {
        headerButton("Save");
        await().until(d -> !editing());
        return this;
    }

    /** Saves, expecting the server to refuse: waits for its message instead. */
    RolesPage saveRefused() {
        headerButton("Save");
        await().until(d -> !errors().isEmpty());
        return this;
    }

    RolesPage cancel() {
        return headerButton("Cancel");
    }

    /** Asks to delete the selected role: its confirmation opens. */
    RolesPage delete() {
        headerButton("Delete");
        await().until(ExpectedConditions.visibilityOfElementLocated(DIALOG));
        return this;
    }

    /** What the delete confirmation says, apart from its title and buttons. */
    String deleteMessage() {
        return driver.findElement(DIALOG).findElement(By.cssSelector("dialog-body")).getText();
    }

    RolesPage confirmDelete() {
        return closeDialog("Delete");
    }

    RolesPage cancelDelete() {
        return closeDialog("Cancel");
    }

    private RolesPage closeDialog(String button) {
        driver.findElement(DIALOG).findElement(By.xpath(".//dialog-actions//button[normalize-space()='" + button + "']")).click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(DIALOG));
        return this;
    }

    boolean editing() {
        return !detail().findElements(By.cssSelector("roles-section-actions")).isEmpty();
    }

    /** Opens "Choose groups" and ticks or unticks each of these groups in its tree, then closes it. */
    RolesPage toggleGroups(String... groups) {
        openPicker("Choose groups");
        for (String group : groups) {
            click(driver.findElement(By.xpath("//roles-picker//label[contains(@class,'checkbox-tree-label') and normalize-space()='" + group + "']/input")));
        }
        return closePicker();
    }

    /** Opens "Choose categories" and ticks or unticks each of these categories (as the list labels them). */
    RolesPage toggleCategories(String... categories) {
        openPicker("Choose categories");
        for (String category : categories) {
            click(driver.findElement(By.xpath("//label[contains(@class,'checkbox-option-list-option') and normalize-space()='" + category + "']/input")));
        }
        return closePicker();
    }

    /** The categories "Choose categories" offers, as labelled; opens the picker and closes it again. */
    List<String> categoryOptions() {
        openPicker("Choose categories");
        List<String> options = driver.findElements(By.cssSelector("popover-button-popover .checkbox-option-list-option"))
                .stream().map(WebElement::getText).toList();
        closePicker();
        return options;
    }

    /** Opens "Choose users" and ticks or unticks each of these users in its list, then closes it. */
    RolesPage toggleUsers(String... users) {
        openPicker("Choose users");
        for (String user : users) {
            click(driver.findElement(By.xpath("//label[contains(@class,'checkbox-option-list-option') and normalize-space()='" + user + "']/input")));
        }
        return closePicker();
    }

    private void openPicker(String label) {
        detail().findElement(By.xpath(".//roles-section//button[normalize-space()='" + label + "']")).click();
        await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("popover-button-popover")));
    }

    /** A pointer press outside the popover closes it: on the role list's blurb, which a popover never covers. */
    private RolesPage closePicker() {
        driver.findElement(By.cssSelector("roles-list .roles-blurb")).click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector("popover-button-popover")));
        return this;
    }

    /** Scrolled into view first: the list of users or groups can run past the popover's own scroll area. */
    private void click(WebElement element) {
        ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block: 'center'})", element);
        element.click();
    }

    private RolesPage headerButton(String label) {
        detail().findElement(By.xpath("./roles-detail-header//button[normalize-space()='" + label + "']")).click();
        return this;
    }

    // --- Helpers ---

    private WebElement section(String heading) {
        return detail().findElement(By.xpath("./roles-section[h3[normalize-space()='" + heading + "']]"));
    }

    private static boolean switchOn(WebElement toggle) {
        return "true".equals(toggle.getAttribute("aria-checked"));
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
