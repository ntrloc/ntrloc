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
 * The admin UI's Inventory view, driven the way a person would: its canvas toolbar (New item, Save, Discard, Clear),
 * the New item dialog, and the items on the canvas.
 */
class InventoryPage {

    private static final By CANVAS = By.cssSelector("inventory-canvas");
    private static final By NODE_LABEL = By.cssSelector(".inventory-node-label");
    private static final By HINT = By.cssSelector(".inventory-canvas-hint");

    private final WebDriver driver;

    private InventoryPage(WebDriver driver) {
        this.driver = driver;
    }

    /** The view, once its canvas has rendered. */
    static InventoryPage of(WebDriver driver) {
        new WebDriverWait(driver, Duration.ofSeconds(15)).until(ExpectedConditions.visibilityOfElementLocated(CANVAS));
        return new InventoryPage(driver);
    }

    /** Puts a new item of this type on the canvas, through the New item dialog. */
    InventoryPage newItem(String itemTypeName) {
        toolbarButton("New item").click();
        WebElement dialog = await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("dialog-view")));
        await().until(d -> dialog.findElement(By.xpath(".//button[contains(@class,'option-list-option')][normalize-space(.)='" + itemTypeName + "']"))).click();
        dialog.findElement(By.xpath(".//button[normalize-space(.)='OK']")).click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(By.cssSelector("dialog-view")));
        return this;
    }

    /** Saves the canvas's changes, waiting until there are none left to save. */
    InventoryPage save() {
        toolbarButton("Save").click();
        await().until(d -> toolbarButton("Save").getText().equals("Save (0)"));
        return this;
    }

    /** Presses Clear; any confirmation it asks for is left to the caller (acceptConfirmation, dismissConfirmation). */
    InventoryPage pressClear() {
        toolbarButton("Clear").click();
        return this;
    }

    /** The question the browser's confirmation asks, after accepting it. */
    String acceptConfirmation() {
        var alert = await().until(ExpectedConditions.alertIsPresent());
        String text = alert.getText();
        alert.accept();
        return text;
    }

    InventoryPage dismissConfirmation() {
        await().until(ExpectedConditions.alertIsPresent()).dismiss();
        return this;
    }

    /** The labels of the items on the canvas. */
    List<String> nodeLabels() {
        return driver.findElements(NODE_LABEL).stream().map(WebElement::getText).toList();
    }

    /** "Save (n)": how many changes wait to be saved. */
    String saveLabel() {
        return toolbarButton("Save").getText();
    }

    boolean isClearEnabled() {
        return toolbarButton("Clear").isEnabled();
    }

    /** Whether the canvas shows its empty-canvas hint. */
    boolean isEmpty() {
        return !driver.findElements(HINT).isEmpty();
    }

    /** A toolbar button by its label's start ("Save" matches "Save (1)"). */
    private WebElement toolbarButton(String label) {
        return driver.findElement(By.xpath("//inventory-canvas-toolbar//button[starts-with(normalize-space(.),'" + label + "')]"));
    }

    private WebDriverWait await() {
        return new WebDriverWait(driver, Duration.ofSeconds(15));
    }
}
